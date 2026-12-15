import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.net.URI;
import java.util.List;
import java.util.concurrent.ExecutionException;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;

/** BlueJ-Einstiegspunkt und Steuerung für die drei Spielmodi. */
public final class Schach implements SchachNetz.Empfaenger {
    enum Modus { LOKAL, PETER, HOST, GAST }

    private final JFrame fenster;
    private final SchachAnsicht ansicht;
    private Schachpartie partie;
    private Modus modus;
    private int auswahl = -1;
    private List<SchachStellung.Zug> ziele = List.of();
    private boolean gedreht;
    private boolean menschWeiss = true;
    private Peter.Schwierigkeit peterSchwierigkeit = Peter.Schwierigkeit.MITTEL;
    private SwingWorker<SchachStellung.Zug, Void> peter;
    private SchachNetz netz;
    private Timer verbindungsZeitlimit;
    private boolean wartetAufBestaetigung;
    private boolean remisVorgemerkt;
    private String meldung = "";
    private String netzAbbruch;

    public static void main(String[] args) {
        starten();
    }

    public static void starten() {
        SwingUtilities.invokeLater(Schach::new);
    }

    private Schach() {
        fenster = new JFrame("Schach gegen Peter");
        fenster.setIconImage(FigurenBilder.bild(SchachStellung.SPRINGER));
        ansicht = new SchachAnsicht(this);
        fenster.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        fenster.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent ereignis) {
                beendeSitzung();
            }
        });
        fenster.setContentPane(ansicht);
        fenster.setMinimumSize(new Dimension(790, 610));
        fenster.setSize(1120, 800);
        fenster.setLocationRelativeTo(null);
        startePeterModus();
        fenster.setVisible(true);
    }

    void startePeterModus() {
        beendeSitzung();
        startePeter(true);
    }

    void zeigeOnline() {
        beendeSitzung();
        ansicht.onlineAnzeigen("");
    }

    void starteLokal() {
        beendeSitzung();
        startePartie(Modus.LOKAL, true);
    }

    void startePeter(boolean weiss) {
        startePartie(Modus.PETER, weiss);
    }

    Peter.Schwierigkeit peterSchwierigkeit() { return peterSchwierigkeit; }

    void setzePeterSchwierigkeit(Peter.Schwierigkeit stufe) {
        if (stufe == null || stufe == peterSchwierigkeit) return;
        peterSchwierigkeit = stufe;
        stoppePeter();
        lassePeterZiehen();
    }

    void neuStarten() {
        if (modus == Modus.LOKAL) startePartie(Modus.LOKAL, true);
        else if (modus == Modus.PETER) ansicht.fragePeterFarbe(menschWeiss);
    }

    private void startePartie(Modus neu, boolean weiss) {
        stoppePeter();
        partie = new Schachpartie();
        modus = neu;
        menschWeiss = weiss;
        gedreht = !weiss;
        netzAbbruch = null;
        wartetAufBestaetigung = false;
        remisVorgemerkt = false;
        meldung = "";
        entferneAuswahl();
        ansicht.partieAnzeigen(modus);
        aktualisiere();
        lassePeterZiehen();
    }

    void dreheBrett() {
        if (modus != Modus.LOKAL) return;
        gedreht = !gedreht;
        aktualisiere();
    }

    void waehleFeld(int feld) {
        if (!darfZiehen()) return;
        if (feld == auswahl) {
            entferneAuswahl();
            aktualisiere();
            return;
        }
        List<SchachStellung.Zug> passend = ziele.stream().filter(zug -> zug.nach() == feld).toList();
        if (!passend.isEmpty()) {
            Schachpartie geoeffnetePartie = partie;
            SchachStellung.Zug zug = passend.get(0);
            if (passend.size() > 1) {
                int typ = ansicht.frageUmwandlung(partie.stellung().weissAmZug());
                if (typ == 0 || geoeffnetePartie != partie || !darfZiehen()) return;
                zug = new SchachStellung.Zug(zug.von(), zug.nach(), typ);
            }
            if (remisVorgemerkt) verarbeiteRemisWunsch(zug);
            else verarbeiteZugWunsch(zug);
            return;
        }
        int figur = partie.stellung().figur(feld);
        if (figur != 0 && (figur > 0) == partie.stellung().weissAmZug()) {
            auswahl = feld;
            ziele = partie.stellung().legaleZuegeVon(feld);
            meldung = "";
        } else if (auswahl != -1) {
            meldung = "Dieses Zielfeld ist für die Figur gesperrt.";
        }
        aktualisiere();
    }

    void ziehePerMaus(int von, int nach) {
        if (!darfZiehen()) return;
        int figur = partie.stellung().figur(von);
        if (figur == 0 || (figur > 0) != partie.stellung().weissAmZug()) return;
        if (von != auswahl) waehleFeld(von);
        waehleFeld(nach);
    }

    void entferneBrettAuswahl() {
        if (partie == null) return;
        entferneAuswahl();
        remisVorgemerkt = false;
        meldung = "";
        aktualisiere();
    }

    void remisReklamieren() {
        if (!darfZiehen()) return;
        if (remisVorgemerkt) {
            remisVorgemerkt = false;
            meldung = "";
            aktualisiere();
        } else if (partie.remisGrund(null) != null) {
            verarbeiteRemisWunsch(null);
        } else {
            remisVorgemerkt = true;
            meldung = "Wähle den Zug, mit dem du Remis reklamieren willst.";
            aktualisiere();
        }
    }

    private void verarbeiteZugWunsch(SchachStellung.Zug zug) {
        if (modus == Modus.GAST) {
            sendeGastAnfrage("SPIEL " + partie.zugzahl() + " " + zug.uci());
        } else if (partie.ziehe(zug)) {
            if (modus == Modus.HOST) sendeOderTrenne("ZUG " + partie.zugzahl() + " " + zug.uci());
            nachAenderung();
        }
    }

    private void verarbeiteRemisWunsch(SchachStellung.Zug vorgesehen) {
        remisVorgemerkt = false;
        if (partie.remisGrund(vorgesehen) == null) {
            meldung = "Für diese Stellung ist noch keine Remisreklamation möglich.";
            aktualisiere();
            return;
        }
        String zugtext = vorgesehen == null ? "-" : vorgesehen.uci();
        if (modus == Modus.GAST) {
            sendeGastAnfrage("ANTRAG " + partie.zugzahl() + " " + zugtext);
        } else if (partie.reklamiereRemis(vorgesehen)) {
            if (modus == Modus.HOST) sendeOderTrenne("REMIS " + partie.zugzahl() + " " + zugtext);
            nachAenderung();
        }
    }

    private void sendeGastAnfrage(String text) {
        wartetAufBestaetigung = true;
        entferneAuswahl();
        meldung = "";
        sendeOderTrenne(text);
        aktualisiere();
    }

    private boolean sendeOderTrenne(String text) {
        if (netz != null && netz.sende(text)) return true;
        if (netz != null) getrennt(netz, "Die Verbindung wurde beendet.");
        return false;
    }

    private void nachAenderung() {
        entferneAuswahl();
        meldung = "";
        wartetAufBestaetigung = false;
        remisVorgemerkt = false;
        aktualisiere();
        lassePeterZiehen();
    }

    private void entferneAuswahl() {
        auswahl = -1;
        ziele = List.of();
    }

    private boolean darfZiehen() {
        if (partie == null || partie.beendet() || netzAbbruch != null || wartetAufBestaetigung) {
            return false;
        }
        return modus == Modus.LOKAL || partie.stellung().weissAmZug() == menschWeiss;
    }

    private void lassePeterZiehen() {
        if (modus != Modus.PETER || partieIstFertigOderAmMenschen() || peter != null) return;
        SchachStellung stellung = partie.stellung();
        Peter.Schwierigkeit stufe = peterSchwierigkeit;
        peter = new SwingWorker<>() {
            @Override
            protected SchachStellung.Zug doInBackground() {
                return Peter.waehleZug(stellung, stufe);
            }

            @Override
            protected void done() {
                if (peter != this || isCancelled()) return;
                peter = null;
                try {
                    if (partie.ziehe(get())) nachAenderung();
                } catch (InterruptedException unterbrechung) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException fehler) {
                    meldung = "Peter konnte keinen Zug berechnen. Starte die Partie neu.";
                    aktualisiere();
                }
            }
        };
        peter.execute();
    }

    private boolean partieIstFertigOderAmMenschen() {
        return partie == null || partie.beendet() || partie.stellung().weissAmZug() == menschWeiss;
    }

    private void stoppePeter() {
        if (peter != null) {
            peter.cancel(true);
            peter = null;
        }
    }

    void hosten(String eingabe) {
        int port;
        try {
            port = Integer.parseInt(eingabe.trim());
            if (port < 1 || port > 65_535) throw new NumberFormatException();
        } catch (NumberFormatException fehler) {
            ansicht.onlineFehler("Bitte einen Port zwischen 1 und 65535 eingeben.");
            return;
        }
        beendeSitzung();
        netz = SchachNetz.gastgeber(port, this);
        ansicht.warteOnline(true, List.of());
        netz.starte();
    }

    void beitreten(String eingabe) {
        URI adresse;
        try {
            adresse = SchachNetz.pruefeAdresse(eingabe);
        } catch (IllegalArgumentException fehler) {
            ansicht.onlineFehler("Bitte die vollständige Einladungsadresse eingeben.");
            return;
        }
        beendeSitzung();
        netz = SchachNetz.gast(adresse, this);
        SchachNetz versuch = netz;
        ansicht.warteOnline(false, List.of());
        verbindungsZeitlimit = new Timer(9_000, ereignis ->
            getrennt(versuch, "Der Gastgeber hat nicht rechtzeitig geantwortet."));
        verbindungsZeitlimit.setRepeats(false);
        verbindungsZeitlimit.start();
        netz.starte();
    }

    @Override
    public void serverBereit(SchachNetz quelle, List<String> adressen) {
        if (quelle == netz && partie == null) ansicht.warteOnline(true, adressen);
    }

    @Override
    public void verbunden(SchachNetz quelle) {
        if (quelle != netz || partie != null) return;
        startePartie(Modus.HOST, true);
        sendeOderTrenne("START 1");
    }

    @Override
    public void nachricht(SchachNetz quelle, String text) {
        if (quelle != netz) return;
        if (partie == null) {
            if ("START 1".equals(text)) {
                stoppeZeitlimit();
                startePartie(Modus.GAST, false);
            } else {
                getrennt(quelle, "Der Gastgeber verwendet ein unbekanntes Schachprotokoll.");
            }
            return;
        }
        if (modus == Modus.HOST) bestaetigeGastNachricht(text);
        else uebernehmeHostNachricht(text);
    }

    private void bestaetigeGastNachricht(String text) {
        String[] felder = text.split(" ", -1);
        if (felder.length != 3 || !passendeZugzahl(felder[1], partie.zugzahl()) ||
            partie.stellung().weissAmZug() || partie.beendet()) {
            sendeOderTrenne("FEHLER");
            return;
        }
        SchachStellung.Zug zug = SchachStellung.Zug.lesen(felder[2]);
        if ("SPIEL".equals(felder[0]) && partie.ziehe(zug)) {
            sendeOderTrenne("ZUG " + partie.zugzahl() + " " + zug.uci());
        } else if ("ANTRAG".equals(felder[0]) && (zug != null || "-".equals(felder[2])) &&
            partie.reklamiereRemis(zug)) {
            sendeOderTrenne("REMIS " + partie.zugzahl() + " " + felder[2]);
        } else {
            sendeOderTrenne("FEHLER");
            return;
        }
        nachAenderung();
    }

    private void uebernehmeHostNachricht(String text) {
        if ("FEHLER".equals(text) && wartetAufBestaetigung) {
            wartetAufBestaetigung = false;
            meldung = "Der Gastgeber hat die Aktion abgelehnt.";
            aktualisiere();
            return;
        }
        String[] felder = text.split(" ", -1);
        if (felder.length == 3) {
            SchachStellung.Zug zug = SchachStellung.Zug.lesen(felder[2]);
            if ("ZUG".equals(felder[0]) && passendeZugzahl(felder[1], partie.zugzahl() + 1) &&
                partie.ziehe(zug)) {
                nachAenderung();
                return;
            }
            if ("REMIS".equals(felder[0]) && passendeZugzahl(felder[1], partie.zugzahl()) &&
                (zug != null || "-".equals(felder[2])) && partie.reklamiereRemis(zug)) {
                nachAenderung();
                return;
            }
        }
        getrennt(netz, "Die Partiestände stimmen nicht mehr überein.");
    }

    private static boolean passendeZugzahl(String text, int erwartet) {
        return Integer.toString(erwartet).equals(text);
    }

    @Override
    public void getrennt(SchachNetz quelle, String grund) {
        if (quelle == null || quelle != netz) return;
        netz = null;
        quelle.schliesse();
        stoppeZeitlimit();
        if (partie == null) {
            ansicht.onlineAnzeigen(grund);
        } else {
            netzAbbruch = grund;
            entferneAuswahl();
            aktualisiere();
        }
    }

    private void stoppeZeitlimit() {
        if (verbindungsZeitlimit != null) {
            verbindungsZeitlimit.stop();
            verbindungsZeitlimit = null;
        }
    }

    private void beendeSitzung() {
        stoppePeter();
        stoppeZeitlimit();
        if (netz != null) {
            netz.schliesse();
            netz = null;
        }
        partie = null;
        modus = null;
    }

    private void aktualisiere() {
        if (partie == null) return;
        boolean weissAmZug = partie.stellung().weissAmZug();
        String farbe = weissAmZug ? "Weiß" : "Schwarz";
        String weiss = switch (modus) {
            case LOKAL -> "Spieler 1";
            case PETER -> menschWeiss ? "Du" : "Peter";
            case HOST -> "Du";
            case GAST -> "Gastgeber";
        };
        String schwarz = switch (modus) {
            case LOKAL -> "Spieler 2";
            case PETER -> menschWeiss ? "Peter" : "Du";
            case HOST -> "Gast";
            case GAST -> "Du";
        };
        String status;
        String anmerkung = meldung;
        if (partie.beendet()) {
            status = "Partie beendet";
            anmerkung = partie.ergebnis();
        } else if (netzAbbruch != null) {
            status = "Verbindung getrennt";
            anmerkung = netzAbbruch;
        } else if (wartetAufBestaetigung) {
            status = "Zug wird geprüft";
        } else if (modus == Modus.PETER && !darfZiehen()) {
            status = "Peter überlegt";
        } else {
            status = farbe + " am Zug";
        }
        if (anmerkung.isEmpty() && !partie.beendet() && netzAbbruch == null) {
            if (partie.stellung().imSchach(weissAmZug)) anmerkung = farbe + " steht im Schach.";
            else if (remisVorgemerkt) anmerkung = "Wähle den Zug für die Remisreklamation.";
            else if (darfZiehen() && partie.remisGrund(null) != null) {
                anmerkung = "Du kannst Remis reklamieren.";
            }
        }
        ansicht.spielbild(new SchachAnsicht.Spielbild(partie, gedreht, auswahl, ziele, darfZiehen(),
            weiss, schwarz, status, anmerkung, !partie.beendet() && netzAbbruch == null,
            remisVorgemerkt));
    }
}
