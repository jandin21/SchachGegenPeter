import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.security.SecureRandom;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;

/** Direkte TCP-Verbindung für eine Partie. Ereignisse landen im Swing-Thread. */
final class SchachNetz {
    interface Empfaenger {
        void serverBereit(SchachNetz quelle, List<String> adressen);
        void verbunden(SchachNetz quelle);
        void nachricht(SchachNetz quelle, String text);
        void getrennt(SchachNetz quelle, String grund);
    }

    private static final String ANMELDUNG = "SCHACH/1 ";
    private static final String PULS = "PING";
    private static final int MAX_NACHRICHT = 128;
    private static final int ANMELDEFRIST = 3_000;
    private static final int LESEFRIST = 15_000;
    private static final String CODE_ZEICHEN = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final int CODE_LAENGE = 4;
    private static final SecureRandom ZUFALL = new SecureRandom();

    private final int port;
    private final URI adresse;
    private final Empfaenger empfaenger;
    private final ArrayBlockingQueue<String> sendewarteschlange = new ArrayBlockingQueue<>(32);
    private final Semaphore freieEreignisse = new Semaphore(32);
    private volatile boolean geschlossen;
    private boolean gestartet;
    private ServerSocket listener;
    private Socket socket;
    private Thread sender;

    static SchachNetz gastgeber(int port, Empfaenger empfaenger) {
        return new SchachNetz(port, null, empfaenger);
    }

    static SchachNetz gast(URI adresse, Empfaenger empfaenger) {
        return new SchachNetz(adresse.getPort(), adresse, empfaenger);
    }

    private SchachNetz(int port, URI adresse, Empfaenger empfaenger) {
        this.port = port;
        this.adresse = adresse;
        this.empfaenger = empfaenger;
    }

    static URI pruefeAdresse(String text) {
        URI ziel = URI.create("//" + text.trim());
        if (ziel.getHost() == null || ziel.getPort() < 1 || ziel.getPort() > 65_535 ||
            ziel.getRawUserInfo() != null || ziel.getRawQuery() != null ||
            ziel.getRawFragment() != null ||
            !ziel.getRawPath().matches("(?i)/[" + CODE_ZEICHEN + "]{" + CODE_LAENGE + "}")) {
            throw new IllegalArgumentException("Erwartet wird IP:Port/Code.");
        }
        return ziel;
    }

    synchronized void starte() {
        if (gestartet || geschlossen) return;
        gestartet = true;
        starteThread(adresse == null ? this::warteAufGast : this::verbindeMitGastgeber,
            "Schach-Netzwerk");
    }

    synchronized boolean sende(String text) {
        return !geschlossen && sender != null && socket != null && !socket.isClosed() &&
            sendewarteschlange.offer(text);
    }

    synchronized void schliesse() {
        geschlossen = true;
        schliesseRessource(listener);
        schliesseRessource(socket);
        if (sender != null) sender.interrupt();
    }

    private void warteAufGast() {
        StringBuilder partiekurzcode = new StringBuilder(CODE_LAENGE);
        for (int i = 0; i < CODE_LAENGE; i++) {
            partiekurzcode.append(CODE_ZEICHEN.charAt(ZUFALL.nextInt(CODE_ZEICHEN.length())));
        }
        String code = partiekurzcode.toString();
        try (ServerSocket server = new ServerSocket()) {
            synchronized (this) {
                if (geschlossen) return;
                listener = server;
            }
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(port));
            List<String> adressen = lokaleAdressen(server.getLocalPort(), code);
            melde(() -> empfaenger.serverBereit(this, adressen));

            while (!geschlossen) {
                try (Socket kandidat = server.accept()) {
                    if (!merkeSocket(kandidat)) return;
                    InputStream eingang = kandidat.getInputStream();
                    OutputStream ausgang = kandidat.getOutputStream();
                    if (!meldeGastAn(kandidat, eingang, ausgang, code)) continue;

                    schliesseRessource(server);
                    spiele(kandidat, eingang, ausgang);
                    return;
                }
            }
        } catch (IOException fehler) {
            meldeTrennung("Der Server konnte Port " + port + " nicht öffnen oder verwenden.");
        }
    }

    private static boolean meldeGastAn(Socket gast, InputStream eingang, OutputStream ausgang,
                                        String code) {
        try {
            String anmeldung = liesNachricht(gast, eingang, ANMELDEFRIST);
            if (!(ANMELDUNG + code).equalsIgnoreCase(anmeldung)) {
                schreibeNachricht(ausgang, "ABGELEHNT");
                return false;
            }
            schreibeNachricht(ausgang, "OK");
            return true;
        } catch (IOException fehler) {
            return false;
        }
    }

    private void verbindeMitGastgeber() {
        try (Socket verbindung = new Socket()) {
            if (!merkeSocket(verbindung)) return;
            verbindung.connect(new InetSocketAddress(adresse.getHost(), port), 5_000);
            InputStream eingang = verbindung.getInputStream();
            OutputStream ausgang = verbindung.getOutputStream();
            schreibeNachricht(ausgang, ANMELDUNG + adresse.getRawPath().substring(1));
            String antwort = liesNachricht(verbindung, eingang, ANMELDEFRIST);
            if ("ABGELEHNT".equals(antwort)) {
                meldeTrennung("Der Gastgeber hat den Partiecode abgelehnt.");
            } else if ("OK".equals(antwort)) {
                spiele(verbindung, eingang, ausgang);
            } else {
                meldeTrennung("Der Gastgeber verwendet ein unbekanntes Schachprotokoll.");
            }
        } catch (IOException fehler) {
            meldeTrennung("Verbindung fehlgeschlagen. Prüfe IP-Adresse, Port und Erreichbarkeit.");
        }
    }

    private synchronized boolean merkeSocket(Socket verbindung) {
        if (geschlossen) return false;
        socket = verbindung;
        return true;
    }

    private void spiele(Socket verbindung, InputStream eingang, OutputStream ausgang) {
        try {
            verbindung.setTcpNoDelay(true);
            synchronized (this) {
                if (geschlossen) return;
                sender = starteThread(() -> sendeNachrichten(verbindung, ausgang), "Schach-Sender");
            }
            if (adresse == null) melde(() -> empfaenger.verbunden(this));

            while (!geschlossen) {
                String text = liesNachricht(verbindung, eingang, LESEFRIST);
                if (PULS.equals(text)) continue;
                if (!freieEreignisse.tryAcquire()) throw new IOException("Zu viele Nachrichten.");
                SwingUtilities.invokeLater(() -> {
                    try {
                        if (!geschlossen) empfaenger.nachricht(this, text);
                    } finally {
                        freieEreignisse.release();
                    }
                });
            }
        } catch (IOException fehler) {
            meldeTrennung("Die Verbindung zum Mitspieler wurde beendet.");
        } finally {
            synchronized (this) {
                if (sender != null) {
                    sender.interrupt();
                    sender = null;
                }
            }
        }
    }

    private void sendeNachrichten(Socket verbindung, OutputStream ausgang) {
        try {
            while (!geschlossen) {
                String text = sendewarteschlange.poll(5, TimeUnit.SECONDS);
                schreibeNachricht(ausgang, text == null ? PULS : text);
            }
        } catch (InterruptedException abbruch) {
            Thread.currentThread().interrupt();
        } catch (IOException fehler) {
            schliesseRessource(verbindung);
        }
    }

    // Ein Längenbyte, gefolgt von genau so vielen druckbaren ASCII-Zeichen.
    private static String liesNachricht(Socket socket, InputStream eingang, int frist)
            throws IOException {
        long ende = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(frist);
        socket.setSoTimeout(frist);
        int laenge = eingang.read();
        if (laenge < 0) throw new EOFException();
        if (laenge == 0 || laenge > MAX_NACHRICHT) throw new IOException("Ungültige Nachrichtenlänge.");

        byte[] daten = new byte[laenge];
        int position = 0;
        while (position < laenge) {
            long rest = ende - System.nanoTime();
            if (rest <= 0) throw new SocketTimeoutException();
            socket.setSoTimeout((int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(rest)));
            int gelesen = eingang.read(daten, position, laenge - position);
            if (gelesen < 0) throw new EOFException();
            position += gelesen;
        }
        for (byte zeichen : daten) {
            if (zeichen < 32 || zeichen > 126) throw new IOException("Ungültiges Zeichen.");
        }
        return new String(daten, StandardCharsets.US_ASCII);
    }

    private static void schreibeNachricht(OutputStream ausgang, String text) throws IOException {
        if (text.isEmpty() || text.length() > MAX_NACHRICHT ||
            text.chars().anyMatch(zeichen -> zeichen < 32 || zeichen > 126)) {
            throw new IOException("Ungültige Schachnachricht.");
        }
        byte[] paket = new byte[text.length() + 1];
        paket[0] = (byte) text.length();
        for (int i = 0; i < text.length(); i++) paket[i + 1] = (byte) text.charAt(i);
        ausgang.write(paket);
    }

    private static Thread starteThread(Runnable aufgabe, String name) {
        Thread thread = new Thread(aufgabe, name);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private static void schliesseRessource(Closeable ressource) {
        if (ressource == null) return;
        try {
            ressource.close();
        } catch (IOException ignoriert) {
            // Die Sitzung wird bereits beendet.
        }
    }

    private void meldeTrennung(String grund) {
        melde(() -> empfaenger.getrennt(this, grund));
    }

    private void melde(Runnable ereignis) {
        SwingUtilities.invokeLater(() -> {
            if (!geschlossen) ereignis.run();
        });
    }

    private static List<String> lokaleAdressen(int port, String code) {
        List<String> adressen = new ArrayList<>();
        String endung = ":" + port + "/" + code;
        try {
            Enumeration<NetworkInterface> adapter = NetworkInterface.getNetworkInterfaces();
            while (adapter != null && adapter.hasMoreElements()) {
                NetworkInterface netz = adapter.nextElement();
                if (!netz.isUp() || netz.isLoopback()) continue;
                for (InetAddress ip : netz.inetAddresses().toList()) {
                    if (ip instanceof Inet4Address && !ip.isLinkLocalAddress()) {
                        adressen.add(ip.getHostAddress() + endung);
                    }
                }
            }
        } catch (SocketException fehler) {
            // Das Programm kann weiterhin auf demselben Rechner getestet werden.
        }
        adressen.add("127.0.0.1" + endung);
        return List.copyOf(adressen);
    }
}
