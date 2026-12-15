import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Verwaltet eine Partie, ihr Ergebnis und die Zugliste in algebraischer Notation. */
public final class Schachpartie {
    private SchachStellung stellung = SchachStellung.start();
    private final List<String> verlauf = new ArrayList<>();
    private final Map<String, Integer> wiederholungen = new HashMap<>();
    private SchachStellung.Zug letzterZug;
    private String ergebnis;

    public Schachpartie() {
        wiederholungen.put(stellung.wiederholungsSchluessel(), 1);
    }

    public SchachStellung stellung() { return stellung; }
    public SchachStellung.Zug letzterZug() { return letzterZug; }
    public List<String> verlauf() { return List.copyOf(verlauf); }
    public int zugzahl() { return verlauf.size(); }
    public String ergebnis() { return ergebnis; }
    public boolean beendet() { return ergebnis != null; }

    public boolean ziehe(SchachStellung.Zug zug) {
        if (beendet() || zug == null || !stellung.legaleZuegeVon(zug.von()).contains(zug)) {
            return false;
        }
        String notation = notiere(zug);
        stellung = stellung.nachZug(zug);
        letzterZug = zug;
        boolean schach = stellung.imSchach(stellung.weissAmZug());
        boolean keineZuege = stellung.legaleZuege().isEmpty();
        verlauf.add(notation + (schach ? (keineZuege ? "#" : "+") : ""));
        int anzahl = wiederholungen.merge(stellung.wiederholungsSchluessel(), 1, Integer::sum);

        if (keineZuege) {
            ergebnis = schach ? (stellung.weissAmZug() ? "Schwarz gewinnt durch Matt."
                : "Weiß gewinnt durch Matt.") : "Remis durch Patt.";
        } else if (stellung.unzureichendesMaterial()) {
            ergebnis = "Remis durch unzureichendes Material.";
        } else if (anzahl >= 5) {
            ergebnis = "Remis durch fünffache Stellungswiederholung.";
        } else if (stellung.halbzugUhr() >= 150) {
            ergebnis = "Remis nach der 75-Züge-Regel.";
        }
        return true;
    }

    /** Ein vorgesehener Zug kann eine Reklamation begründen, ohne ausgeführt zu werden. */
    public String remisGrund(SchachStellung.Zug vorgesehen) {
        if (beendet()) return null;
        SchachStellung pruefstellung = stellung;
        int weitereWiederholung = 0;
        if (vorgesehen != null) {
            if (!stellung.legaleZuegeVon(vorgesehen.von()).contains(vorgesehen)) return null;
            pruefstellung = stellung.nachZug(vorgesehen);
            weitereWiederholung = 1;
        }
        if (wiederholungen.getOrDefault(pruefstellung.wiederholungsSchluessel(), 0) +
            weitereWiederholung >= 3) return "Remis durch dreifache Stellungswiederholung.";
        if (pruefstellung.halbzugUhr() >= 100) return "Remis nach der 50-Züge-Regel.";
        return null;
    }

    public boolean reklamiereRemis(SchachStellung.Zug vorgesehen) {
        String grund = remisGrund(vorgesehen);
        if (grund == null) return false;
        ergebnis = grund;
        return true;
    }

    private String notiere(SchachStellung.Zug zug) {
        int figur = Math.abs(stellung.figur(zug.von()));
        if (figur == SchachStellung.KOENIG && Math.abs(zug.nach() - zug.von()) == 2) {
            return zug.nach() > zug.von() ? "O-O" : "O-O-O";
        }
        String start = SchachStellung.feldname(zug.von());
        boolean schlaegt = stellung.istSchlagzug(zug);
        StringBuilder text = new StringBuilder();
        if (figur == SchachStellung.BAUER) {
            if (schlaegt) text.append(start.charAt(0));
        } else {
            text.append(" PNBRQK".charAt(figur));
            boolean mehrdeutig = false, gleicheSpalte = false, gleicheReihe = false;
            for (SchachStellung.Zug anderer : stellung.legaleZuege()) {
                if (anderer.nach() != zug.nach() || anderer.von() == zug.von() ||
                    Math.abs(stellung.figur(anderer.von())) != figur) continue;
                mehrdeutig = true;
                gleicheSpalte |= anderer.von() % 8 == zug.von() % 8;
                gleicheReihe |= anderer.von() / 8 == zug.von() / 8;
            }
            if (mehrdeutig) {
                if (!gleicheSpalte) text.append(start.charAt(0));
                else if (!gleicheReihe) text.append(start.charAt(1));
                else text.append(start);
            }
        }
        if (schlaegt) text.append('x');
        text.append(SchachStellung.feldname(zug.nach()));
        if (zug.umwandlung() != 0) text.append('=').append(" PNBRQK".charAt(zug.umwandlung()));
        return text.toString();
    }
}
