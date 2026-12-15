import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.java_websocket.WebSocket;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.drafts.Draft_6455;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.handshake.ServerHandshake;
import org.java_websocket.server.WebSocketServer;

/** WebSocket-Transport für genau eine Partie. Ereignisse landen im Swing-Thread. */
final class SchachNetz {
    interface Empfaenger {
        void serverBereit(SchachNetz quelle, List<String> adressen);
        void verbunden(SchachNetz quelle);
        void nachricht(SchachNetz quelle, String text);
        void getrennt(SchachNetz quelle, String grund);
    }

    private static final int MAX_NACHRICHT = 128;
    private static final int MAX_FRAME = 512;

    private final Empfaenger empfaenger;
    private final WebSocketServer server;
    private final WebSocketClient client;
    private final AtomicReference<WebSocket> gast = new AtomicReference<>();
    private volatile boolean geschlossen;

    static SchachNetz gastgeber(int port, Empfaenger empfaenger) {
        return new SchachNetz(port, null, empfaenger);
    }

    static SchachNetz gast(URI adresse, Empfaenger empfaenger) {
        return new SchachNetz(0, adresse, empfaenger);
    }

    private SchachNetz(int port, URI adresse, Empfaenger empfaenger) {
        this.empfaenger = empfaenger;
        if (adresse == null) {
            client = null;
            String suchpfad = "/schach/" + UUID.randomUUID().toString().replace("-", "");
            server = erzeugeServer(port, suchpfad);
            server.setDaemon(true);
            server.setConnectionLostTimeout(15);
        } else {
            server = null;
            client = erzeugeClient(adresse);
            client.setDaemon(true);
            client.setConnectionLostTimeout(15);
        }
    }

    static URI pruefeAdresse(String text) {
        URI uri = URI.create(text.trim());
        String schema = uri.getScheme();
        if (!("ws".equalsIgnoreCase(schema) || "wss".equalsIgnoreCase(schema)) ||
            uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawFragment() != null ||
            !uri.getRawPath().matches("/schach/[0-9a-f]{32}") ||
            uri.getPort() == 0 || uri.getPort() > 65535) {
            throw new IllegalArgumentException("Bitte die vollständige Einladungsadresse eingeben.");
        }
        return uri;
    }

    void starte() {
        if (server != null) server.start();
        else client.connect();
    }

    boolean sende(String text) {
        WebSocket gegenstelle = server != null ? gast.get() : client;
        if (geschlossen || gegenstelle == null || !gegenstelle.isOpen()) return false;
        try {
            gegenstelle.send(text);
            return true;
        } catch (org.java_websocket.exceptions.WebsocketNotConnectedException abbruch) {
            return false;
        }
    }

    void schliesse() {
        geschlossen = true;
        if (client != null) {
            client.close();
        } else {
            Thread aufraeumen = new Thread(() -> {
                try {
                    server.stop(350);
                } catch (InterruptedException abbruch) {
                    Thread.currentThread().interrupt();
                }
            }, "Schach-WebSocket beenden");
            aufraeumen.setDaemon(true);
            aufraeumen.start();
        }
    }

    private WebSocketServer erzeugeServer(int port, String pfad) {
        return new WebSocketServer(new InetSocketAddress(port), 1, List.of(neuerDraft())) {
            @Override
            public void onStart() {
                List<String> adressen = lokaleAdressen(getPort(), pfad);
                melde(() -> empfaenger.serverBereit(SchachNetz.this, adressen));
            }

            @Override
            public void onOpen(WebSocket verbindung, ClientHandshake handshake) {
                if (!pfad.equals(handshake.getResourceDescriptor()) ||
                    !gast.compareAndSet(null, verbindung)) {
                    verbindung.close(1008, "Einladung ungültig oder Partie besetzt.");
                    return;
                }
                melde(() -> empfaenger.verbunden(SchachNetz.this));
            }

            @Override
            public void onMessage(WebSocket verbindung, String text) {
                if (verbindung == gast.get()) empfange(verbindung, text);
            }

            @Override
            public void onMessage(WebSocket verbindung, ByteBuffer daten) {
                verbindung.close(1003, "Nur Textnachrichten");
            }

            @Override
            public void onClose(WebSocket verbindung, int code, String grund, boolean vonGegner) {
                if (verbindung == gast.get()) meldeTrennung("Die Verbindung zum Gast wurde beendet.");
            }

            @Override
            public void onError(WebSocket verbindung, Exception fehler) {
                if (verbindung == null) {
                    meldeTrennung("Der Server konnte den Port " + port + " nicht öffnen.");
                } else if (verbindung == gast.get()) {
                    meldeTrennung("Die Verbindung zum Gast ist fehlgeschlagen.");
                }
            }
        };
    }

    private WebSocketClient erzeugeClient(URI adresse) {
        return new WebSocketClient(adresse, neuerDraft(), null, 6_000) {
            @Override
            public void onOpen(ServerHandshake handshake) { }

            @Override
            public void onMessage(String text) {
                empfange(this, text);
            }

            @Override
            public void onMessage(ByteBuffer daten) {
                close(1003, "Nur Textnachrichten");
            }

            @Override
            public void onClose(int code, String grund, boolean vonGegner) {
                meldeTrennung(code == 1008 ? "Einladung ungültig oder Partie bereits besetzt."
                    : "Die Verbindung zum Gastgeber wurde beendet.");
            }

            @Override
            public void onError(Exception fehler) {
                meldeTrennung("Verbindung fehlgeschlagen. Prüfe Adresse und Erreichbarkeit.");
            }
        };
    }

    private static Draft_6455 neuerDraft() {
        return new Draft_6455(List.of(), MAX_FRAME);
    }

    private void empfange(WebSocket verbindung, String text) {
        if (text.isEmpty() || text.length() > MAX_NACHRICHT) {
            verbindung.close(1008, "Ungültige Nachricht");
        } else {
            melde(() -> empfaenger.nachricht(this, text));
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

    private static List<String> lokaleAdressen(int port, String pfad) {
        List<String> adressen = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> adapter = NetworkInterface.getNetworkInterfaces();
            while (adapter != null && adapter.hasMoreElements()) {
                NetworkInterface netz = adapter.nextElement();
                if (!netz.isUp() || netz.isLoopback()) continue;
                for (InetAddress ip : netz.inetAddresses().toList()) {
                    if (ip instanceof Inet4Address && !ip.isLinkLocalAddress()) {
                        adressen.add("ws://" + ip.getHostAddress() + ":" + port + pfad);
                    }
                }
            }
        } catch (SocketException fehler) {
            // Der Test auf demselben Rechner bleibt bei fehlender Netzwerkauskunft möglich.
        }
        adressen.add("ws://127.0.0.1:" + port + pfad);
        return List.copyOf(adressen);
    }
}
