import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Unveränderliche Brettstellung. Positive Figuren sind weiß, negative schwarz. */
public final class SchachStellung {
    public static final int BAUER = 1, SPRINGER = 2, LAEUFER = 3,
        TURM = 4, DAME = 5, KOENIG = 6;
    private static final int WEISS_KURZ = 1, WEISS_LANG = 2,
        SCHWARZ_KURZ = 4, SCHWARZ_LANG = 8;
    private static final int[] UMWANDLUNGEN = { DAME, TURM, LAEUFER, SPRINGER };
    private static final int[][] SPRUENGE = {
        {-2, -1}, {-2, 1}, {-1, -2}, {-1, 2}, {1, -2}, {1, 2}, {2, -1}, {2, 1}
    };
    private static final int[][] RICHTUNGEN = {
        {-1, 0}, {1, 0}, {0, -1}, {0, 1}, {-1, -1}, {-1, 1}, {1, -1}, {1, 1}
    };

    private final int[] brett;
    private final boolean weiss;
    private final int rochaden;
    private final int enPassant;
    private final int halbzugUhr;
    private final int weisserKoenig;
    private final int schwarzerKoenig;

    private SchachStellung(int[] brett, boolean weiss, int rochaden, int enPassant,
                          int halbzugUhr, int weisserKoenig, int schwarzerKoenig) {
        this.brett = brett;
        this.weiss = weiss;
        this.rochaden = rochaden;
        this.enPassant = enPassant;
        this.halbzugUhr = halbzugUhr;
        this.weisserKoenig = weisserKoenig;
        this.schwarzerKoenig = schwarzerKoenig;
    }

    public static SchachStellung start() {
        int[] reihe = { TURM, SPRINGER, LAEUFER, DAME, KOENIG, LAEUFER, SPRINGER, TURM };
        int[] brett = new int[64];
        for (int spalte = 0; spalte < 8; spalte++) {
            brett[spalte] = -reihe[spalte];
            brett[8 + spalte] = -BAUER;
            brett[48 + spalte] = BAUER;
            brett[56 + spalte] = reihe[spalte];
        }
        return new SchachStellung(brett, true, 15, -1, 0, 60, 4);
    }

    public record Zug(int von, int nach, int umwandlung) {
        public String uci() {
            String koordinaten = feldname(von) + feldname(nach);
            return umwandlung == 0 ? koordinaten : koordinaten + " pnbrq".charAt(umwandlung);
        }

        public static Zug lesen(String text) {
            if (text == null || !text.matches("[a-h][1-8][a-h][1-8][qrbn]?")) {
                return null;
            }
            int von = feldnummer(text.charAt(0), text.charAt(1));
            int nach = feldnummer(text.charAt(2), text.charAt(3));
            int typ = text.length() == 5 ? " pnbrq".indexOf(text.charAt(4)) : 0;
            return new Zug(von, nach, typ);
        }
    }

    public static String feldname(int feld) {
        return "" + (char) ('a' + feld % 8) + (8 - feld / 8);
    }

    private static int feldnummer(char spalte, char reihe) {
        return (8 - (reihe - '0')) * 8 + spalte - 'a';
    }

    public int figur(int feld) { return brett[feld]; }
    public boolean weissAmZug() { return weiss; }
    public int halbzugUhr() { return halbzugUhr; }
    public int koenig(boolean weiss) { return weiss ? weisserKoenig : schwarzerKoenig; }

    public boolean imSchach(boolean weiss) {
        return angegriffen(koenig(weiss), !weiss, brett);
    }

    public List<Zug> legaleZuege() {
        return legaleZuege(false);
    }

    List<Zug> legaleTaktischeZuege() {
        return legaleZuege(true);
    }

    private List<Zug> legaleZuege(boolean taktisch) {
        List<Zug> zuege = new ArrayList<>();
        for (int feld = 0; feld < 64; feld++) {
            if (eigeneFigur(feld)) fuegeLegaleZuegeHinzu(feld, zuege, taktisch);
        }
        return zuege;
    }

    boolean hatLegalenZug() {
        List<Zug> zuege = new ArrayList<>();
        for (int feld = 0; feld < 64; feld++) {
            if (!eigeneFigur(feld)) continue;
            fuegeLegaleZuegeHinzu(feld, zuege, false);
            if (!zuege.isEmpty()) return true;
        }
        return false;
    }

    public List<Zug> legaleZuegeVon(int feld) {
        List<Zug> zuege = new ArrayList<>();
        if (feld >= 0 && feld < 64 && eigeneFigur(feld)) fuegeLegaleZuegeHinzu(feld, zuege, false);
        return zuege;
    }

    private boolean eigeneFigur(int feld) {
        return weiss ? brett[feld] > 0 : brett[feld] < 0;
    }

    private void fuegeLegaleZuegeHinzu(int feld, List<Zug> zuege, boolean taktisch) {
        int zeile = feld / 8, spalte = feld % 8;
        switch (Math.abs(brett[feld])) {
            case BAUER -> bauernzuege(feld, zeile, spalte, zuege, taktisch);
            case SPRINGER -> {
                for (int[] sprung : SPRUENGE) {
                    pruefeZiel(feld, zeile + sprung[0], spalte + sprung[1], zuege, taktisch);
                }
            }
            case LAEUFER -> linienzuege(feld, 4, 8, 7, zuege, taktisch);
            case TURM -> linienzuege(feld, 0, 4, 7, zuege, taktisch);
            case DAME -> linienzuege(feld, 0, 8, 7, zuege, taktisch);
            case KOENIG -> {
                linienzuege(feld, 0, 8, 1, zuege, taktisch);
                if (!taktisch) {
                    rochade(feld, true, zuege);
                    rochade(feld, false, zuege);
                }
            }
            default -> throw new IllegalStateException("Unbekannte Figur");
        }
    }

    private void bauernzuege(int feld, int zeile, int spalte, List<Zug> zuege, boolean taktisch) {
        int richtung = weiss ? -1 : 1;
        int neueZeile = zeile + richtung;
        int vor = neueZeile * 8 + spalte;
        if (brett[vor] == 0 && (!taktisch || neueZeile == 0 || neueZeile == 7)) {
            fuegeBauernzugHinzu(feld, vor, zuege);
            int doppeltVor = vor + 8 * richtung;
            if (zeile == (weiss ? 6 : 1) && brett[doppeltVor] == 0) {
                fuegeWennLegalHinzu(new Zug(feld, doppeltVor, 0), zuege);
            }
        }
        for (int neben = spalte - 1; neben <= spalte + 1; neben += 2) {
            if (!aufBrett(neueZeile, neben)) continue;
            int ziel = neueZeile * 8 + neben;
            if (ziel == enPassant || (brett[ziel] != 0 && schlagbar(ziel))) {
                fuegeBauernzugHinzu(feld, ziel, zuege);
            }
        }
    }

    private void fuegeBauernzugHinzu(int von, int nach, List<Zug> zuege) {
        if (nach / 8 == 0 || nach / 8 == 7) {
            for (int typ : UMWANDLUNGEN) fuegeWennLegalHinzu(new Zug(von, nach, typ), zuege);
        } else {
            fuegeWennLegalHinzu(new Zug(von, nach, 0), zuege);
        }
    }

    private void linienzuege(int feld, int ersteRichtung, int ende, int reichweite,
                             List<Zug> zuege, boolean taktisch) {
        for (int richtung = ersteRichtung; richtung < ende; richtung++) {
            int zeile = feld / 8, spalte = feld % 8;
            for (int schritt = 0; schritt < reichweite; schritt++) {
                zeile += RICHTUNGEN[richtung][0];
                spalte += RICHTUNGEN[richtung][1];
                if (!pruefeZiel(feld, zeile, spalte, zuege, taktisch)) break;
            }
        }
    }

    /** Liefert true, wenn die Figur auf dieser Linie weiterziehen könnte. */
    private boolean pruefeZiel(int von, int zeile, int spalte, List<Zug> zuege, boolean taktisch) {
        if (!aufBrett(zeile, spalte)) return false;
        int nach = zeile * 8 + spalte;
        if ((!taktisch || brett[nach] != 0) && schlagbar(nach)) {
            fuegeWennLegalHinzu(new Zug(von, nach, 0), zuege);
        }
        return brett[nach] == 0;
    }

    private boolean schlagbar(int feld) {
        return !eigeneFigur(feld) && Math.abs(brett[feld]) != KOENIG;
    }

    private void rochade(int feld, boolean kurz, List<Zug> zuege) {
        int marke = weiss ? (kurz ? WEISS_KURZ : WEISS_LANG) :
            (kurz ? SCHWARZ_KURZ : SCHWARZ_LANG);
        if ((rochaden & marke) == 0) return;
        int schritt = kurz ? 1 : -1;
        int zwischen = feld + schritt;
        int ziel = zwischen + schritt;
        int turmfeld = feld + (kurz ? 3 : -4);
        if (brett[turmfeld] != (weiss ? TURM : -TURM) ||
            brett[zwischen] != 0 || brett[ziel] != 0 ||
            (!kurz && brett[ziel - 1] != 0) || imSchach(weiss)) return;
        if (nachZug(new Zug(feld, zwischen, 0)).imSchach(weiss)) return;
        fuegeWennLegalHinzu(new Zug(feld, ziel, 0), zuege);
    }

    private void fuegeWennLegalHinzu(Zug zug, List<Zug> zuege) {
        if (!nachZug(zug).imSchach(weiss)) zuege.add(zug);
    }

    private static boolean angegriffen(int feld, boolean vonWeiss, int[] brett) {
        int zeile = feld / 8, spalte = feld % 8;
        int vorzeichen = vonWeiss ? 1 : -1;
        int bauernZeile = zeile + vorzeichen;
        for (int seite = -1; seite <= 1; seite += 2) {
            if (aufBrett(bauernZeile, spalte + seite) &&
                brett[bauernZeile * 8 + spalte + seite] == vorzeichen * BAUER) return true;
        }
        for (int[] sprung : SPRUENGE) {
            int y = zeile + sprung[0], x = spalte + sprung[1];
            if (aufBrett(y, x) && brett[y * 8 + x] == vorzeichen * SPRINGER) return true;
        }
        for (int richtung = 0; richtung < RICHTUNGEN.length; richtung++) {
            int dy = RICHTUNGEN[richtung][0], dx = RICHTUNGEN[richtung][1];
            for (int y = zeile + dy, x = spalte + dx; aufBrett(y, x); y += dy, x += dx) {
                int figur = brett[y * 8 + x];
                if (figur == 0) continue;
                int typ = figur * vorzeichen;
                if (typ == DAME || typ == (richtung < 4 ? TURM : LAEUFER) ||
                    (typ == KOENIG && y == zeile + dy && x == spalte + dx)) return true;
                break;
            }
        }
        return false;
    }

    private static boolean aufBrett(int zeile, int spalte) {
        return zeile >= 0 && zeile < 8 && spalte >= 0 && spalte < 8;
    }

    public boolean istSchlagzug(Zug zug) {
        return brett[zug.nach()] != 0 ||
            (Math.abs(brett[zug.von()]) == BAUER && zug.nach() == enPassant &&
             zug.von() % 8 != zug.nach() % 8);
    }

    /** Interner Übergang für Zugprüfung und Suche. Schachpartie prüft Eingaben vorher. */
    SchachStellung nachZug(Zug zug) {
        int von = zug.von(), nach = zug.nach();
        int figur = brett[von], typ = Math.abs(figur);
        int[] neu = brett.clone();
        neu[von] = 0;
        neu[nach] = zug.umwandlung() == 0 ? figur : (weiss ? 1 : -1) * zug.umwandlung();
        if (typ == BAUER && nach == enPassant && von % 8 != nach % 8) {
            neu[von / 8 * 8 + nach % 8] = 0;
        }
        int rechte = rochaden;
        if (typ == KOENIG) {
            rechte &= weiss ? ~(WEISS_KURZ | WEISS_LANG) : ~(SCHWARZ_KURZ | SCHWARZ_LANG);
            if (Math.abs(nach - von) == 2) {
                int turmVon = nach > von ? von + 3 : von - 4;
                int turmNach = (von + nach) / 2;
                neu[turmNach] = neu[turmVon];
                neu[turmVon] = 0;
            }
        }
        rechte &= ~(turmrecht(von) | turmrecht(nach));
        int enPassantNeu = typ == BAUER && Math.abs(nach - von) == 16 ? (von + nach) / 2 : -1;
        int halbzugNeu = typ == BAUER || brett[nach] != 0 ? 0 : halbzugUhr + 1;
        return new SchachStellung(neu, !weiss, rechte, enPassantNeu, halbzugNeu,
            figur == KOENIG ? nach : weisserKoenig, figur == -KOENIG ? nach : schwarzerKoenig);
    }

    private static int turmrecht(int feld) {
        return switch (feld) {
            case 0 -> SCHWARZ_LANG;
            case 7 -> SCHWARZ_KURZ;
            case 56 -> WEISS_LANG;
            case 63 -> WEISS_KURZ;
            default -> 0;
        };
    }

    long suchSchluessel() {
        long hash = 0xcbf29ce484222325L;
        for (int figur : brett) hash = (hash ^ (figur + 6)) * 0x100000001b3L;
        long zustand = ((halbzugUhr * 65L + enPassant + 1) * 16 + rochaden) * 2 + (weiss ? 1 : 0);
        return (hash ^ zustand) * 0x100000001b3L;
    }

    String wiederholungsSchluessel() {
        int ziel = -1;
        if (enPassant >= 0) {
            int zeile = enPassant / 8 + (weiss ? 1 : -1);
            for (int seite : new int[] { -1, 1 }) {
                int spalte = enPassant % 8 + seite;
                if (!aufBrett(zeile, spalte)) continue;
                int von = zeile * 8 + spalte;
                if (brett[von] == (weiss ? BAUER : -BAUER) &&
                    !nachZug(new Zug(von, enPassant, 0)).imSchach(weiss)) ziel = enPassant;
            }
        }
        return Arrays.toString(brett) + ':' + weiss + ':' + rochaden + ':' + ziel;
    }

    boolean unzureichendesMaterial() {
        int leichteFiguren = 0, springer = 0, laeuferfarbe = -1;
        for (int feld = 0; feld < 64; feld++) {
            switch (Math.abs(brett[feld])) {
                case 0, KOENIG -> { }
                case SPRINGER -> { springer++; leichteFiguren++; }
                case LAEUFER -> {
                    int farbe = (feld / 8 + feld % 8) % 2;
                    if (laeuferfarbe != -1 && laeuferfarbe != farbe) return false;
                    laeuferfarbe = farbe;
                    leichteFiguren++;
                }
                default -> { return false; }
            }
        }
        return leichteFiguren <= 1 || springer == 0;
    }
}
