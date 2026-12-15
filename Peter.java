import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CancellationException;

/** Peters Zugwahl per Negamax mit Alpha-Beta-Schnitt. */
public final class Peter {
    public enum Schwierigkeit {
        LEICHT("Leicht", 2, 0, 180),
        MITTEL("Mittel", 4, 4, 650),
        STARK("Stark", 7, 7, 1_800);

        private final String name;
        private final int tiefe, ruhetiefe, zeitlimitMs;

        Schwierigkeit(String name, int tiefe, int ruhetiefe, int zeitlimitMs) {
            this.name = name;
            this.tiefe = tiefe;
            this.ruhetiefe = ruhetiefe;
            this.zeitlimitMs = zeitlimitMs;
        }

        @Override
        public String toString() { return name; }
    }

    private static final int MATT = 100_000;
    private static final int UNENDLICH = MATT + 1;
    private static final int[] WERT = { 0, 100, 320, 335, 500, 930, 20_000 };
    private static final int EROEFFNUNGSMATERIAL = 6_480;
    private static final long A_LINIE = 0x0101010101010101L;

    private Peter() { }

    public static SchachStellung.Zug waehleZug(SchachStellung stellung, Schwierigkeit stufe) {
        return new Suche(stufe.tiefe, stufe.ruhetiefe, stufe.zeitlimitMs).waehleZug(stellung);
    }

    public static SchachStellung.Zug waehleZug(SchachStellung stellung, int tiefe) {
        if (tiefe < 1 || tiefe > 4) throw new IllegalArgumentException("Suchtiefe 1–4 erwartet.");
        return new Suche(tiefe, Schwierigkeit.MITTEL.ruhetiefe, Schwierigkeit.STARK.zeitlimitMs)
            .waehleZug(stellung);
    }

    private enum Grenze { GENAU, UNTEN, OBEN }

    private record Eintrag(long schluessel, int tiefe, int wert, Grenze grenze, SchachStellung.Zug zug) { }

    private static final class Suche {
        private final int haupttiefe, ruhetiefe;
        private final long ende;
        private final Eintrag[] tabelle = new Eintrag[1 << 15];

        Suche(int haupttiefe, int ruhetiefe, int zeitlimitMs) {
            this.haupttiefe = haupttiefe;
            this.ruhetiefe = ruhetiefe;
            ende = System.nanoTime() + zeitlimitMs * 1_000_000L;
        }

        SchachStellung.Zug waehleZug(SchachStellung stellung) {
            pruefeAbbruch();
            List<SchachStellung.Zug> zuege = stellung.legaleZuege();
            if (zuege.isEmpty()) return null;
            if (zuege.size() == 1) return zuege.get(0);

            Collections.shuffle(zuege);
            sortiere(stellung, zuege, null);
            SchachStellung.Zug bester = zuege.get(0);
            for (int tiefe = 1; tiefe <= haupttiefe; tiefe++) {
                SchachStellung.Zug kandidat = bester;
                int alpha = -UNENDLICH;
                zuege.remove(bester);
                zuege.add(0, bester);
                try {
                    for (SchachStellung.Zug zug : zuege) {
                        int wert = -suche(stellung.nachZug(zug), tiefe - 1, 1, -UNENDLICH, -alpha);
                        if (wert > alpha) {
                            kandidat = zug;
                            alpha = wert;
                        }
                        if (alpha == MATT - 1) return kandidat;
                    }
                } catch (Zeitlimit erreicht) {
                    break;
                }
                bester = kandidat;
                if (alpha >= MATT - tiefe) break;
            }
            return bester;
        }

        private int suche(SchachStellung stellung, int tiefe, int abstand, int alpha, int beta) {
            if (tiefe == 0) return ruhesuche(stellung, ruhetiefe, abstand, alpha, beta);
            pruefeZeit();

            long schluessel = stellung.suchSchluessel();
            int index = (int) (schluessel ^ (schluessel >>> 32)) & (tabelle.length - 1);
            Eintrag eintrag = tabelle[index];
            if (eintrag != null && eintrag.schluessel() != schluessel) eintrag = null;
            if (eintrag != null && eintrag.tiefe() >= tiefe) {
                int wert = verschiebeMattdistanz(eintrag.wert(), -abstand);
                if (eintrag.grenze() == Grenze.GENAU ||
                    (eintrag.grenze() == Grenze.UNTEN && wert >= beta) ||
                    (eintrag.grenze() == Grenze.OBEN && wert <= alpha)) return wert;
            }

            List<SchachStellung.Zug> zuege = stellung.legaleZuege();
            if (zuege.isEmpty()) return stellung.imSchach(stellung.weissAmZug()) ? -MATT + abstand : 0;
            if (remis(stellung)) return 0;
            sortiere(stellung, zuege, eintrag == null ? null : eintrag.zug());
            int startAlpha = alpha;
            int besterWert = -UNENDLICH;
            SchachStellung.Zug bester = zuege.get(0);
            for (SchachStellung.Zug zug : zuege) {
                int wert = -suche(stellung.nachZug(zug), tiefe - 1, abstand + 1, -beta, -alpha);
                if (wert > besterWert) {
                    besterWert = wert;
                    bester = zug;
                }
                alpha = Math.max(alpha, wert);
                if (alpha >= beta) break;
            }
            if (eintrag == null || tiefe >= eintrag.tiefe()) {
                Grenze grenze = besterWert >= beta ? Grenze.UNTEN
                    : besterWert <= startAlpha ? Grenze.OBEN : Grenze.GENAU;
                tabelle[index] = new Eintrag(schluessel, tiefe, verschiebeMattdistanz(besterWert, abstand),
                    grenze, bester);
            }
            return besterWert;
        }

        private int ruhesuche(SchachStellung stellung, int tiefe, int abstand, int alpha, int beta) {
            pruefeZeit();
            boolean schach = stellung.imSchach(stellung.weissAmZug());
            if (tiefe == 0) {
                if (!stellung.hatLegalenZug()) return schach ? -MATT + abstand : 0;
                return remis(stellung) ? 0 : bewertung(stellung);
            }

            // Bei Schach zählen alle legalen Antworten, sonst nur Schläge und Umwandlungen.
            List<SchachStellung.Zug> zuege = schach ? stellung.legaleZuege() : stellung.legaleTaktischeZuege();
            if (zuege.isEmpty()) {
                if (schach) return -MATT + abstand;
                if (!stellung.hatLegalenZug()) return 0;
            }
            if (remis(stellung)) return 0;

            int besterWert = schach ? -UNENDLICH : bewertung(stellung);
            if (besterWert >= beta) return besterWert;
            alpha = Math.max(alpha, besterWert);
            sortiere(stellung, zuege, null);
            for (SchachStellung.Zug zug : zuege) {
                int wert = -ruhesuche(stellung.nachZug(zug), tiefe - 1, abstand + 1, -beta, -alpha);
                besterWert = Math.max(besterWert, wert);
                alpha = Math.max(alpha, wert);
                if (alpha >= beta) break;
            }
            return besterWert;
        }

        private void pruefeZeit() {
            pruefeAbbruch();
            if (System.nanoTime() - ende >= 0) throw new Zeitlimit();
        }
    }

    private static void pruefeAbbruch() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
    }

    private static boolean remis(SchachStellung stellung) {
        return stellung.halbzugUhr() >= 150 || stellung.unzureichendesMaterial();
    }

    // Mattwerte relativ zur gespeicherten Stellung ablegen und beim Lesen zurückrechnen.
    private static int verschiebeMattdistanz(int wert, int abstand) {
        if (wert >= MATT - 100) return wert + abstand;
        if (wert <= -MATT + 100) return wert - abstand;
        return wert;
    }

    private static void sortiere(SchachStellung stellung, List<SchachStellung.Zug> zuege,
                                 SchachStellung.Zug bevorzugt) {
        zuege.sort(Comparator.comparingInt(
            (SchachStellung.Zug zug) -> zug.equals(bevorzugt) ? Integer.MAX_VALUE : zugPrioritaet(stellung, zug))
            .reversed());
    }

    private static int zugPrioritaet(SchachStellung stellung, SchachStellung.Zug zug) {
        int opfer = Math.abs(stellung.figur(zug.nach()));
        if (opfer == 0 && stellung.istSchlagzug(zug)) opfer = SchachStellung.BAUER;
        int angreifer = Math.abs(stellung.figur(zug.von()));
        int schlagWert = opfer == 0 ? 0 : 20_000 + 16 * WERT[opfer] - WERT[angreifer];
        return schlagWert + WERT[zug.umwandlung()] * 8 + zentrum(zug.nach()) - zentrum(zug.von());
    }

    private static int bewertung(SchachStellung stellung) {
        int summe = 0, material = 0, laeuferWeiss = 0, laeuferSchwarz = 0;
        long bauernWeiss = 0, bauernSchwarz = 0;
        for (int feld = 0; feld < 64; feld++) {
            int figur = stellung.figur(feld);
            int typ = Math.abs(figur);
            if (typ == 0 || typ == SchachStellung.KOENIG) continue;

            if (figur == SchachStellung.BAUER) bauernWeiss |= 1L << feld;
            if (figur == -SchachStellung.BAUER) bauernSchwarz |= 1L << feld;
            if (figur == SchachStellung.LAEUFER) laeuferWeiss++;
            if (figur == -SchachStellung.LAEUFER) laeuferSchwarz++;
            if (typ != SchachStellung.BAUER) material += WERT[typ];

            int zentrum = zentrum(feld);
            int bonus = switch (typ) {
                case SchachStellung.BAUER -> 2 * zentrum;
                case SchachStellung.SPRINGER -> 5 * zentrum;
                case SchachStellung.LAEUFER -> 3 * zentrum;
                default -> zentrum;
            };
            summe += Integer.signum(figur) * (WERT[typ] + bonus);
        }
        if (laeuferWeiss >= 2) summe += 25;
        if (laeuferSchwarz >= 2) summe -= 25;
        summe += bauernbonus(bauernWeiss, bauernSchwarz, true);
        summe -= bauernbonus(bauernSchwarz, bauernWeiss, false);
        int phasenmaterial = Math.min(material, EROEFFNUNGSMATERIAL);
        summe += koenigsbonus(stellung.koenig(true), bauernWeiss, true, phasenmaterial);
        summe -= koenigsbonus(stellung.koenig(false), bauernSchwarz, false, phasenmaterial);
        return stellung.weissAmZug() ? summe : -summe;
    }

    private static int zentrum(int feld) {
        return 14 - Math.abs(7 - 2 * (feld / 8)) - Math.abs(7 - 2 * (feld % 8));
    }

    private static int bauernbonus(long eigene, long gegner, boolean weiss) {
        int bonus = 0;
        for (long uebrig = eigene; uebrig != 0; uebrig &= uebrig - 1) {
            int feld = Long.numberOfTrailingZeros(uebrig);
            int zeile = feld / 8, spalte = feld % 8;
            long linie = A_LINIE << spalte;
            long nachbarn = (spalte > 0 ? linie >>> 1 : 0) | (spalte < 7 ? linie << 1 : 0);
            long davor = weiss ? (1L << (8 * zeile)) - 1 : -1L << (8 * (zeile + 1));
            if ((eigene & nachbarn) == 0) bonus -= 11;
            if ((eigene & linie & davor) != 0) bonus -= 14;
            if ((gegner & (linie | nachbarn) & davor) == 0) {
                int vorgerueckt = weiss ? 6 - zeile : zeile - 1;
                bonus += 10 + 3 * vorgerueckt * vorgerueckt;
            }
        }
        return bonus;
    }

    private static int koenigsbonus(int feld, long bauern, boolean weiss, int material) {
        int zeile = feld / 8, spalte = feld % 8;
        int zentrum = zentrum(feld);
        int sicherheit = -3 * zentrum;
        if (zeile == (weiss ? 7 : 0) && (spalte == 2 || spalte == 6)) sicherheit += 24;
        int vor = zeile + (weiss ? -1 : 1);
        if (vor >= 0 && vor < 8) {
            for (int x = Math.max(0, spalte - 1); x <= Math.min(7, spalte + 1); x++) {
                if ((bauern & (1L << (vor * 8 + x))) != 0) sicherheit += 9;
            }
        }
        return (material * sicherheit + (EROEFFNUNGSMATERIAL - material) * 4 * zentrum) / EROEFFNUNGSMATERIAL;
    }

    private static final class Zeitlimit extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Zeitlimit() { super(null, null, false, false); }
    }
}
