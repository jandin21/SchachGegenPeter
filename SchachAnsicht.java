import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicComboBoxUI;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.plaf.basic.BasicTabbedPaneUI;

/** Swing-Ansichten, Eingabefelder und Darstellung des Bretts. */
final class SchachAnsicht extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final Color HINTERGRUND = new Color(0x16161D);
    private static final Color KARTE = new Color(0x212128);
    private static final Color FELD = new Color(0x2B2B35);
    private static final Color RAHMEN = new Color(0x40404D);
    private static final Color TEXT = new Color(0xEBE9FC);
    private static final Color NEBEN = new Color(0xB4B1C6);
    private static final Color AKZENT = new Color(0x59D2A5);
    private static final Color DUNKELGRUEN = new Color(0x28463E);
    private static final Color WARNUNG = new Color(0xF0B49F);

    private final Schach steuerung;
    private final JPanel inhalt = neuesPanel(new BorderLayout(24, 0));
    private final Brett brett;
    private final SpielerLeiste oben = new SpielerLeiste();
    private final SpielerLeiste unten = new SpielerLeiste();
    private JLabel statusTitel;
    private JTextArea statusText;
    private JLabel zugZaehler;
    private JPanel historie;
    private JScrollPane zugScroll;
    private JButton remis;
    private JTextArea onlineMeldung;
    private int angezeigteZuege;
    private String adresseingabe = "";
    private String porteingabe = "8765";

    record Spielbild(Schachpartie partie, boolean gedreht, int auswahl,
                     List<SchachStellung.Zug> ziele, boolean bedienbar, String weiss,
                     String schwarz, String status, String meldung,
                     boolean amZugAnzeigen, boolean remisVorgemerkt) { }

    SchachAnsicht(Schach steuerung) {
        super(new BorderLayout());
        this.steuerung = steuerung;
        setBackground(HINTERGRUND);
        brett = new Brett();

        JTabbedPane modi = new JTabbedPane();
        modi.setUI(new ModusTabs());
        modi.setFont(font(14, true));
        modi.setBackground(KARTE);
        modi.setForeground(TEXT);
        modi.setOpaque(true);
        modi.getAccessibleContext().setAccessibleName("Spielmodi");
        modi.addTab("Gegen Peter", neuesPanel(new BorderLayout()));
        modi.addTab("Zwei am PC", neuesPanel(new BorderLayout()));
        modi.addTab("Online spielen", neuesPanel(new BorderLayout()));

        inhalt.setOpaque(true);
        inhalt.setBackground(HINTERGRUND);
        inhalt.setBorder(new EmptyBorder(22, 30, 24, 30));
        ((JPanel) modi.getSelectedComponent()).add(inhalt, BorderLayout.CENTER);
        modi.addChangeListener(ereignis -> {
            ((JPanel) modi.getSelectedComponent()).add(inhalt, BorderLayout.CENTER);
            switch (modi.getSelectedIndex()) {
                case 0 -> steuerung.startePeterModus();
                case 1 -> steuerung.starteLokal();
                case 2 -> steuerung.zeigeOnline();
            }
        });
        add(modi, BorderLayout.CENTER);
    }

    void fragePeterFarbe(boolean weiss) {
        JPanel seite = neuesPanel(null);
        seite.setLayout(new BoxLayout(seite, BoxLayout.Y_AXIS));
        seite.setOpaque(true);
        seite.setBackground(KARTE);
        seite.setBorder(new EmptyBorder(18, 20, 20, 20));
        JDialog dialog = dialog("Neue Partie gegen Peter", seite);

        JComboBox<String> farbe = auswahlBox("Weiß", "Schwarz", "Zufällig");
        farbe.setSelectedIndex(weiss ? 0 : 1);
        beschriftetesFeld(seite, "Deine Farbe", farbe);
        abstand(seite, 22);
        JButton starten = knopf("Partie starten", true, () -> {
            boolean spieleWeiss = switch (farbe.getSelectedIndex()) {
                case 0 -> true;
                case 1 -> false;
                default -> Math.random() < 0.5;
            };
            dialog.dispose();
            steuerung.startePeter(spieleWeiss);
        });
        JPanel aktionen = neuesPanel(new GridLayout(1, 2, 8, 0));
        aktionen.add(knopf("Abbrechen", false, dialog::dispose));
        aktionen.add(starten);
        baustein(seite, aktionen);
        zeigeDialog(dialog, starten);
    }

    void onlineAnzeigen(String fehler) {
        JPanel seite = seitenFlaeche();
        baustein(seite, label("Partie erstellen", 17, true, TEXT));
        abstand(seite, 8);
        JTextField port = eingabe(porteingabe);
        JPanel host = neuesPanel(new BorderLayout(9, 0));
        host.add(port, BorderLayout.CENTER);
        JButton erstellen = knopf("Erstellen", true, () -> {
            porteingabe = port.getText();
            steuerung.hosten(porteingabe);
        });
        host.add(erstellen, BorderLayout.EAST);
        port.addActionListener(ereignis -> erstellen.doClick());
        JLabel portLabel = label("Serverport", 13, true, NEBEN);
        portLabel.setLabelFor(port);
        baustein(seite, portLabel);
        abstand(seite, 6);
        baustein(seite, volleBreite(host, 39));
        abstand(seite, 16);

        JPanel linie = new JPanel();
        linie.setBackground(RAHMEN);
        baustein(seite, volleBreite(linie, 1));
        abstand(seite, 15);
        baustein(seite, label("Partie beitreten", 17, true, TEXT));
        abstand(seite, 8);
        JTextField adresse = eingabe(adresseingabe);
        beschriftetesFeld(seite, "IP-Adresse:Port/Code", adresse);
        abstand(seite, 8);
        JButton beitreten = knopf("Verbinden", false, () -> {
            adresseingabe = adresse.getText();
            steuerung.beitreten(adresseingabe);
        });
        baustein(seite, volleBreite(beitreten, 39));
        adresse.addActionListener(ereignis -> beitreten.doClick());

        abstand(seite, 12);
        onlineMeldung = textBlock(fehler, 13, WARNUNG, 58);
        baustein(seite, onlineMeldung);
        seite.add(Box.createVerticalGlue());
        zeige(seite, false);
        brett.vorschau();
    }

    void onlineFehler(String fehler) {
        if (onlineMeldung != null) onlineMeldung.setText(fehler);
    }

    void warteOnline(boolean gastgeber, List<String> adressen) {
        JPanel seite = seitenFlaeche();
        String ueberschrift = gastgeber ? "Partie erstellen" : "Partie beitreten";
        baustein(seite, label(ueberschrift, 27, true, TEXT));
        abstand(seite, 20);
        if (!gastgeber) {
            baustein(seite, label("Verbindung wird aufgebaut …", 15, true, AKZENT));
        } else if (adressen.isEmpty()) {
            baustein(seite, label("Server startet …", 15, true, AKZENT));
        } else {
            baustein(seite, label("Warte auf einen Mitspieler", 16, true, AKZENT));
            abstand(seite, 17);
            Map<String, String> nachName = new LinkedHashMap<>();
            for (String adresse : adressen) {
                String ip = SchachNetz.pruefeAdresse(adresse).getHost();
                String name = "127.0.0.1".equals(ip) ? "Dieser PC · " + ip : ip;
                nachName.put(name, adresse);
            }
            JComboBox<String> netzwerke = auswahlBox(nachName.keySet().toArray(String[]::new));
            beschriftetesFeld(seite, "Netzwerkadresse", netzwerke);
            abstand(seite, 12);
            JTextField link = eingabe(adressen.get(0));
            link.setEditable(false);
            link.setCaretPosition(0);
            netzwerke.addActionListener(ereignis -> {
                link.setText(nachName.get(netzwerke.getSelectedItem()));
                link.setCaretPosition(0);
            });
            beschriftetesFeld(seite, "IP-Adresse:Port/Code", link);
            abstand(seite, 8);
            JTextArea rueckmeldung = textBlock("Teile die Einladung mit deinem Mitspieler.", 13, NEBEN, 56);
            baustein(seite, volleBreite(knopf("Einladung kopieren", true, () -> {
                try {
                    Toolkit.getDefaultToolkit().getSystemClipboard()
                        .setContents(new StringSelection(link.getText()), null);
                    rueckmeldung.setText("Einladung wurde kopiert.");
                } catch (IllegalStateException fehler) {
                    link.requestFocusInWindow();
                    link.selectAll();
                    rueckmeldung.setText("Einladung markiert. Du kannst sie manuell kopieren.");
                }
            }), 41));
            abstand(seite, 9);
            baustein(seite, rueckmeldung);
        }
        abstand(seite, 14);
        baustein(seite, volleBreite(knopf("Abbrechen", false, steuerung::zeigeOnline), 39));
        seite.add(Box.createVerticalGlue());
        zeige(seite, false);
        brett.vorschau();
    }

    void partieAnzeigen(Schach.Modus modus) {
        JPanel seite = seitenFlaeche();
        statusTitel = label("", 24, true, TEXT);
        statusText = textBlock("", 14, NEBEN, 47);
        baustein(seite, statusTitel);
        abstand(seite, 7);
        baustein(seite, statusText);
        if (modus == Schach.Modus.PETER) {
            JComboBox<Peter.Schwierigkeit> stufen = auswahlBox(Peter.Schwierigkeit.values());
            stufen.setSelectedItem(steuerung.peterSchwierigkeit());
            stufen.addActionListener(ereignis ->
                steuerung.setzePeterSchwierigkeit(stufen.getItemAt(stufen.getSelectedIndex())));
            beschriftetesFeld(seite, "Peters Spielstärke", stufen);
            abstand(seite, 16);
        }

        JPanel verlaufKopf = neuesPanel(new BorderLayout());
        verlaufKopf.add(label("Zugliste", 16, true, TEXT), BorderLayout.WEST);
        zugZaehler = label("", 13, false, NEBEN);
        verlaufKopf.add(zugZaehler, BorderLayout.EAST);
        baustein(seite, volleBreite(verlaufKopf, 25));
        abstand(seite, 8);

        historie = neuesPanel(new BorderLayout());
        zugScroll = new JScrollPane(historie);
        zugScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        zugScroll.getViewport().setBackground(FELD);
        zugScroll.setBorder(BorderFactory.createLineBorder(RAHMEN));
        zugScroll.setPreferredSize(new Dimension(0, 145));
        zugScroll.setMinimumSize(new Dimension(0, 65));
        zugScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        zugScroll.getVerticalScrollBar().setUI(new DunkleScrollbar());
        zugScroll.getVerticalScrollBar().setUnitIncrement(27);
        baustein(seite, zugScroll);
        angezeigteZuege = -1;
        abstand(seite, 14);

        JPanel aktionen = neuesPanel(new GridLayout(1, 0, 8, 0));
        remis = knopf("Remis reklamieren", false, steuerung::remisReklamieren);
        aktionen.add(remis);
        if (modus == Schach.Modus.LOKAL) {
            aktionen.add(knopf("Brett drehen", false, steuerung::dreheBrett));
        }
        baustein(seite, volleBreite(aktionen, 38));
        abstand(seite, 8);
        boolean online = modus == Schach.Modus.HOST || modus == Schach.Modus.GAST;
        JButton wechseln = online
            ? knopf("Online-Menü", false, steuerung::zeigeOnline)
            : knopf("Neue Partie", true, steuerung::neuStarten);
        baustein(seite, volleBreite(wechseln, 38));
        zeige(seite, true);
    }

    void spielbild(Spielbild bild) {
        Schachpartie partie = bild.partie();
        SchachStellung stellung = partie.stellung();
        brett.aktualisiere(bild);
        statusTitel.setText(bild.status());
        statusText.setText(bild.meldung());
        remis.setEnabled(bild.bedienbar());
        remis.setText(bild.remisVorgemerkt() ? "Abbrechen" : "Remis reklamieren");
        remis.getAccessibleContext().setAccessibleName(
            bild.remisVorgemerkt() ? "Remisreklamation abbrechen" : "Remis reklamieren");
        boolean aktiv = bild.amZugAnzeigen();
        oben.aktualisiere(bild.gedreht(), bild.gedreht() ? bild.weiss() : bild.schwarz(),
            aktiv && stellung.weissAmZug() == bild.gedreht());
        unten.aktualisiere(!bild.gedreht(), bild.gedreht() ? bild.schwarz() : bild.weiss(),
            aktiv && stellung.weissAmZug() != bild.gedreht());
        if (partie.zugzahl() != angezeigteZuege) aktualisiereZugliste(partie.verlauf());
    }

    private void aktualisiereZugliste(List<String> zuege) {
        angezeigteZuege = zuege.size();
        historie.removeAll();
        zugZaehler.setText(zuege.isEmpty() ? "" : ((zuege.size() + 1) / 2) + " Züge");
        if (zuege.isEmpty()) {
            JLabel leer = label("Noch keine Züge", 14, false, NEBEN);
            leer.setBorder(new EmptyBorder(12, 12, 12, 12));
            historie.add(leer, BorderLayout.NORTH);
        } else {
            JPanel reihen = neuesPanel(new GridLayout(0, 1));
            reihen.add(zugReihe("", "Weiß", "Schwarz", false, false, false));
            for (int i = 0; i < zuege.size(); i += 2) {
                String schwarz = i + 1 < zuege.size() ? zuege.get(i + 1) : "";
                reihen.add(zugReihe((i / 2 + 1) + ".", zuege.get(i), schwarz,
                    (i / 2) % 2 == 0, i == zuege.size() - 1, i + 1 == zuege.size() - 1));
            }
            historie.add(reihen, BorderLayout.NORTH);
        }
        historie.revalidate();
        historie.repaint();
        JScrollPane scroll = zugScroll;
        SwingUtilities.invokeLater(() ->
            scroll.getVerticalScrollBar().setValue(scroll.getVerticalScrollBar().getMaximum()));
    }

    private static JPanel zugReihe(String nummer, String weiss, String schwarz,
                                  boolean abwechselnd, boolean aktivWeiss, boolean aktivSchwarz) {
        JPanel reihe = neuesPanel(new BorderLayout(7, 0));
        reihe.setOpaque(true);
        reihe.setBackground(abwechselnd ? KARTE : FELD);
        reihe.setBorder(new EmptyBorder(3, 10, 3, 10));
        reihe.setPreferredSize(new Dimension(0, 26));
        JLabel nr = label(nummer, 13, false, NEBEN);
        nr.setPreferredSize(new Dimension(32, 20));
        reihe.add(nr, BorderLayout.WEST);
        JPanel eintraege = neuesPanel(new GridLayout(1, 2, 8, 0));
        eintraege.add(label(weiss, 14, aktivWeiss, aktivWeiss ? AKZENT : TEXT));
        eintraege.add(label(schwarz, 14, aktivSchwarz, aktivSchwarz ? AKZENT : TEXT));
        reihe.add(eintraege, BorderLayout.CENTER);
        return reihe;
    }

    int frageUmwandlung(boolean weiss) {
        int[] figuren = { SchachStellung.DAME, SchachStellung.TURM,
            SchachStellung.LAEUFER, SchachStellung.SPRINGER };
        String[] namen = { "Dame", "Turm", "Läufer", "Springer" };
        JPanel auswahl = neuesPanel(new BorderLayout(0, 14));
        auswahl.setOpaque(true);
        auswahl.setBackground(KARTE);
        auswahl.setBorder(new EmptyBorder(16, 16, 16, 16));
        auswahl.add(label("Wähle die neue Figur", 17, true, TEXT), BorderLayout.NORTH);
        JPanel figurenWahl = neuesPanel(new GridLayout(1, 4, 8, 0));
        JDialog dialog = dialog("Bauernumwandlung", auswahl);
        int[] ausgewaehlt = { 0 };
        JButton dame = null;
        for (int i = 0; i < figuren.length; i++) {
            int typ = figuren[i];
            JButton knopf = knopf(namen[i], false, () -> {
                ausgewaehlt[0] = typ;
                dialog.dispose();
            });
            knopf.setIcon(new FigurenIcon(weiss ? typ : -typ, 45));
            knopf.setVerticalTextPosition(SwingConstants.BOTTOM);
            knopf.setHorizontalTextPosition(SwingConstants.CENTER);
            knopf.setPreferredSize(new Dimension(89, 84));
            figurenWahl.add(knopf);
            if (i == 0) dame = knopf;
        }
        auswahl.add(figurenWahl, BorderLayout.CENTER);
        zeigeDialog(dialog, dame);
        return ausgewaehlt[0];
    }

    private JDialog dialog(String titel, JPanel inhalt) {
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(this), titel,
            Dialog.ModalityType.DOCUMENT_MODAL);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dialog.setResizable(false);
        dialog.setContentPane(inhalt);
        dialog.getRootPane().registerKeyboardAction(ereignis -> dialog.dispose(),
            KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        return dialog;
    }

    private void zeigeDialog(JDialog dialog, JButton standardaktion) {
        dialog.getRootPane().setDefaultButton(standardaktion);
        dialog.pack();
        dialog.setLocationRelativeTo(this);
        dialog.setVisible(true);
    }

    private void zeige(JPanel seite, boolean mitSpielern) {
        inhalt.removeAll();
        int spielerAbstand = 8;
        JPanel links = new JPanel(new BorderLayout(0, spielerAbstand)) {
            private static final long serialVersionUID = 1L;

            @Override
            public void doLayout() {
                super.doLayout();
                if (!mitSpielern) return;
                int kachel = brett.kachelGroesse();
                if (kachel <= 0) return;
                int hoehe = 8 * kachel + Brett.KOORDINATENRAND;
                int y = brett.getY() + (brett.getHeight() - hoehe) / 2;
                brett.setBounds(brett.getX(), y, brett.getWidth(), hoehe);
                int x = brett.getX() + brett.startX(kachel);
                int breite = 8 * kachel;
                oben.setBounds(x, y - spielerAbstand - oben.getHeight(), breite, oben.getHeight());
                unten.setBounds(x, y + hoehe + spielerAbstand, breite, unten.getHeight());
            }
        };
        links.setOpaque(false);
        if (mitSpielern) {
            links.add(oben, BorderLayout.NORTH);
            links.add(unten, BorderLayout.SOUTH);
        }
        links.add(brett, BorderLayout.CENTER);
        inhalt.add(links, BorderLayout.CENTER);
        JScrollPane seitenScroll = new JScrollPane(seite);
        seitenScroll.setBorder(null);
        seitenScroll.setOpaque(false);
        seitenScroll.getViewport().setOpaque(false);
        seitenScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        seitenScroll.getVerticalScrollBar().setUI(new DunkleScrollbar());
        seitenScroll.getVerticalScrollBar().setUnitIncrement(20);
        seitenScroll.setPreferredSize(new Dimension(334, 0));
        inhalt.add(seitenScroll, BorderLayout.EAST);
        inhalt.revalidate();
        inhalt.repaint();
    }

    private static JPanel seitenFlaeche() {
        return new SeitenFlaeche();
    }

    private static final class SeitenFlaeche extends Flaeche implements javax.swing.Scrollable {
        private static final long serialVersionUID = 1L;

        SeitenFlaeche() {
            super(KARTE, RAHMEN, 20, null);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            setBorder(new EmptyBorder(22, 20, 20, 20));
        }

        public boolean getScrollableTracksViewportWidth() { return true; }
        public boolean getScrollableTracksViewportHeight() {
            return getParent() instanceof javax.swing.JViewport &&
                getParent().getHeight() >= getPreferredSize().height;
        }
        public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        public int getScrollableUnitIncrement(java.awt.Rectangle bereich, int achse, int richtung) {
            return 20;
        }

        public int getScrollableBlockIncrement(java.awt.Rectangle bereich, int achse, int richtung) {
            return Math.max(20, bereich.height - 20);
        }
    }

    private static JPanel neuesPanel(java.awt.LayoutManager layout) {
        JPanel panel = new JPanel(layout);
        panel.setOpaque(false);
        return panel;
    }

    private static JLabel label(String text, int groesse, boolean fett, Color farbe) {
        JLabel label = new JLabel(text);
        label.setForeground(farbe);
        label.setFont(font(groesse, fett));
        return label;
    }

    private static Font font(int groesse, boolean fett) {
        return new Font(Font.SANS_SERIF, fett ? Font.BOLD : Font.PLAIN, groesse);
    }

    private static JTextArea textBlock(String text, int groesse, Color farbe, int hoehe) {
        JTextArea bereich = new JTextArea(text);
        bereich.setFont(font(groesse, false));
        bereich.setForeground(farbe);
        bereich.setOpaque(false);
        bereich.setEditable(false);
        bereich.setFocusable(false);
        bereich.setWrapStyleWord(true);
        bereich.setLineWrap(true);
        bereich.setMargin(new Insets(0, 0, 0, 0));
        return volleBreite(bereich, hoehe);
    }

    private static <T extends JComponent> T volleBreite(T feld, int hoehe) {
        feld.setPreferredSize(new Dimension(50, hoehe));
        feld.setMinimumSize(new Dimension(0, hoehe));
        feld.setMaximumSize(new Dimension(Integer.MAX_VALUE, hoehe));
        return feld;
    }

    private static void baustein(JPanel panel, JComponent baustein) {
        baustein.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(baustein);
    }

    private static void abstand(JPanel panel, int hoehe) {
        panel.add(Box.createVerticalStrut(hoehe));
    }

    private static void beschriftetesFeld(JPanel panel, String text, JComponent feld) {
        JLabel label = label(text, 13, true, NEBEN);
        label.setLabelFor(feld);
        baustein(panel, label);
        abstand(panel, 6);
        baustein(panel, volleBreite(feld, 39));
    }

    private static JTextField eingabe(String vorgabe) {
        JTextField feld = new JTextField(vorgabe);
        feld.setFont(font(14, false));
        feld.setForeground(TEXT);
        feld.setBackground(FELD);
        feld.setCaretColor(TEXT);
        feld.setSelectionColor(DUNKELGRUEN);
        feld.setSelectedTextColor(TEXT);
        feld.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(RAHMEN), new EmptyBorder(4, 9, 4, 9)));
        return feld;
    }

    @SafeVarargs
    private static <T> JComboBox<T> auswahlBox(T... werte) {
        JComboBox<T> auswahl = new JComboBox<>(werte);
        auswahl.setFont(font(14, false));
        auswahl.setBackground(FELD);
        auswahl.setForeground(TEXT);
        auswahl.setBorder(BorderFactory.createLineBorder(RAHMEN));
        auswahl.setUI(new BasicComboBoxUI() {
            @Override
            public void paintCurrentValueBackground(Graphics grafik, java.awt.Rectangle rechteck,
                                                    boolean fokus) {
                grafik.setColor(FELD);
                grafik.fillRect(rechteck.x, rechteck.y, rechteck.width, rechteck.height);
                if (fokus) {
                    grafik.setColor(AKZENT);
                    grafik.drawRect(rechteck.x, rechteck.y, rechteck.width - 1, rechteck.height - 1);
                }
            }

            @Override
            protected JButton createArrowButton() {
                JButton pfeil = knopf("⌄", false, null);
                pfeil.setFocusable(false);
                pfeil.setPreferredSize(new Dimension(30, 32));
                return pfeil;
            }
        });
        auswahl.setRenderer(new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(JList<?> liste, Object wert, int index,
                    boolean markiert, boolean fokus) {
                JLabel zeile = (JLabel) super.getListCellRendererComponent(liste, wert, index, markiert, fokus);
                zeile.setForeground(TEXT);
                zeile.setBackground(markiert && index >= 0 ? DUNKELGRUEN : FELD);
                zeile.setOpaque(index >= 0);
                zeile.setBorder(new EmptyBorder(4, 8, 4, 8));
                return zeile;
            }
        });
        return auswahl;
    }

    private static JButton knopf(String text, boolean primaer, Runnable aktion) {
        JButton knopf = new Knopf(text, primaer);
        if (aktion != null) knopf.addActionListener(ereignis -> aktion.run());
        return knopf;
    }

    private record FigurenIcon(int figur, int groesse) implements Icon {
        @Override
        public int getIconWidth() { return groesse; }

        @Override
        public int getIconHeight() { return groesse; }

        @Override
        public void paintIcon(Component komponente, Graphics grafik, int x, int y) {
            Graphics2D g = (Graphics2D) grafik.create();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(FigurenBilder.bild(figur), x, y, groesse, groesse, null);
            g.dispose();
        }
    }

    private static final class ModusTabs extends BasicTabbedPaneUI {
        @Override
        protected void installDefaults() {
            super.installDefaults();
            tabInsets = new Insets(8, 16, 8, 16);
            selectedTabPadInsets = new Insets(0, 0, 0, 0);
            tabAreaInsets = new Insets(0, 30, 0, 30);
            contentBorderInsets = new Insets(1, 0, 0, 0);
        }

        @Override
        protected void paintTabBackground(Graphics g, int position, int index, int x, int y,
                                          int breite, int hoehe, boolean ausgewaehlt) {
            g.setColor(ausgewaehlt || index == getRolloverTab() ? FELD : KARTE);
            g.fillRect(x, y, breite, hoehe);
        }

        @Override
        protected void setRolloverTab(int index) {
            int vorher = getRolloverTab();
            super.setRolloverTab(index);
            if (vorher != index) tabPane.repaint();
        }

        @Override
        protected void paintText(Graphics g, int position, Font font, FontMetrics metrik, int index,
                                 String titel, java.awt.Rectangle rechteck, boolean ausgewaehlt) {
            g.setColor(ausgewaehlt ? AKZENT : TEXT);
            g.setFont(font);
            g.drawString(titel, rechteck.x, rechteck.y + metrik.getAscent());
        }

        @Override
        protected void paintTabBorder(Graphics g, int position, int index, int x, int y,
                                      int breite, int hoehe, boolean ausgewaehlt) {
            if (ausgewaehlt) {
                g.setColor(AKZENT);
                g.fillRect(x, y + hoehe - 2, breite, 2);
            }
        }

        @Override
        protected void paintFocusIndicator(Graphics g, int position, java.awt.Rectangle[] flaechen,
                                           int index, java.awt.Rectangle icon, java.awt.Rectangle text,
                                           boolean ausgewaehlt) {
            if (ausgewaehlt && tabPane.hasFocus()) {
                java.awt.Rectangle tab = flaechen[index];
                g.setColor(AKZENT);
                g.drawRect(tab.x + 3, tab.y + 3, tab.width - 7, tab.height - 8);
            }
        }

        @Override
        protected void paintContentBorder(Graphics g, int position, int index) {
            int y = calculateTabAreaHeight(position, runCount, maxTabHeight);
            g.setColor(RAHMEN);
            g.drawLine(0, y, tabPane.getWidth() - 1, y);
        }
    }

    private static class Flaeche extends JPanel {
        private static final long serialVersionUID = 1L;
        private final Color farbe, umriss;
        private final int radius;

        Flaeche(Color farbe, Color umriss, int radius, java.awt.LayoutManager layout) {
            super(layout);
            this.farbe = farbe;
            this.umriss = umriss;
            this.radius = radius;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics grafik) {
            super.paintComponent(grafik);
            Graphics2D g = (Graphics2D) grafik.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(farbe);
            g.fillRoundRect(0, 0, getWidth(), getHeight(), radius, radius);
            if (umriss != null) {
                g.setColor(umriss);
                g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
            }
            g.dispose();
        }
    }

    private static final class Knopf extends JButton {
        private static final long serialVersionUID = 1L;
        private final boolean primaer;

        Knopf(String text, boolean primaer) {
            super(text);
            this.primaer = primaer;
            setOpaque(false);
            setContentAreaFilled(false);
            setBorder(new EmptyBorder(8, 12, 8, 12));
            setFocusPainted(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setForeground(primaer ? HINTERGRUND : TEXT);
            setFont(font(13, true));
        }

        @Override
        protected void paintComponent(Graphics grafik) {
            Graphics2D g = (Graphics2D) grafik.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Color farbe = primaer ? AKZENT : FELD;
            if (getModel().isPressed()) farbe = farbe.darker();
            else if (getModel().isRollover() && isEnabled()) farbe = heller(farbe);
            if (!isEnabled()) farbe = KARTE;
            g.setColor(farbe);
            g.fillRoundRect(0, 0, getWidth(), getHeight(), 11, 11);
            g.setColor(hasFocus() && primaer ? HINTERGRUND : hasFocus() ? AKZENT : RAHMEN);
            g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 11, 11);
            g.dispose();
            super.paintComponent(grafik);
        }

        private static Color heller(Color farbe) {
            return new Color(Math.min(255, farbe.getRed() + 12), Math.min(255, farbe.getGreen() + 12),
                Math.min(255, farbe.getBlue() + 12));
        }
    }

    private static final class DunkleScrollbar extends BasicScrollBarUI {
        @Override
        protected void configureScrollBarColors() {
            thumbColor = NEBEN;
            trackColor = FELD;
        }

        @Override
        protected JButton createDecreaseButton(int orientierung) { return ohnePfeil(); }

        @Override
        protected JButton createIncreaseButton(int orientierung) { return ohnePfeil(); }

        private static JButton ohnePfeil() {
            JButton pfeil = new JButton();
            Dimension groesse = new Dimension(0, 0);
            pfeil.setPreferredSize(groesse);
            pfeil.setMinimumSize(groesse);
            pfeil.setMaximumSize(groesse);
            return pfeil;
        }

        @Override
        public Dimension getPreferredSize(JComponent komponent) {
            return new Dimension(9, 9);
        }
    }

    private static final class SpielerLeiste extends Flaeche {
        private static final long serialVersionUID = 1L;
        private final Icon weissIcon = new FigurenIcon(SchachStellung.KOENIG, 35);
        private final Icon schwarzIcon = new FigurenIcon(-SchachStellung.KOENIG, 35);
        private final JLabel bild = new JLabel();
        private final JLabel name = label("", 15, true, TEXT);
        private final JLabel farbe = label("", 12, false, NEBEN);
        private final JLabel amZug = label("Am Zug", 12, true, AKZENT);

        SpielerLeiste() {
            super(KARTE, RAHMEN, 13, new BorderLayout(9, 0));
            setPreferredSize(new Dimension(0, 48));
            setBorder(new EmptyBorder(4, 11, 4, 12));
            JPanel texte = neuesPanel(new GridLayout(2, 1));
            texte.add(name);
            texte.add(farbe);
            add(bild, BorderLayout.WEST);
            add(texte, BorderLayout.CENTER);
            add(amZug, BorderLayout.EAST);
        }

        void aktualisiere(boolean weiss, String spieler, boolean aktiv) {
            bild.setIcon(weiss ? weissIcon : schwarzIcon);
            name.setText(spieler);
            farbe.setText(weiss ? "Weiß" : "Schwarz");
            amZug.setVisible(aktiv);
        }
    }

    private final class Brett extends JComponent {
        private static final long serialVersionUID = 1L;
        private static final int KOORDINATENRAND = 25;
        private static final Color HELL = new Color(0xF0D9B5);
        private static final Color DUNKEL = new Color(0xB58863);
        private static final Color LETZTER_HELL = new Color(0xB6D6AD);
        private static final Color LETZTER_DUNKEL = new Color(0x9DB584);
        private static final Color SCHACH = new Color(0xDC8F7F);
        private static final Color ZIEL = new Color(26, 48, 34, 103);
        private SchachStellung stellung;
        private SchachStellung.Zug letzterZug;
        private final boolean[] markiert = new boolean[64];
        private boolean gedreht, bedienbar, fokusSichtbar;
        private int auswahl = -1, mausStart = -1, tastaturFeld = 52;

        Brett() {
            setFocusable(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));
            MouseAdapter maus = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent ereignis) {
                    if (bedienbar && SwingUtilities.isLeftMouseButton(ereignis)) {
                        mausStart = getroffen(ereignis);
                    }
                }

                @Override
                public void mouseReleased(MouseEvent ereignis) {
                    int start = mausStart;
                    mausStart = -1;
                    if (!bedienbar || start < 0 || !SwingUtilities.isLeftMouseButton(ereignis)) return;
                    int ziel = getroffen(ereignis);
                    if (ziel < 0) return;
                    requestFocusInWindow();
                    fokusSichtbar = false;
                    tastaturFeld = ziel;
                    if (start == ziel) steuerung.waehleFeld(ziel);
                    else steuerung.ziehePerMaus(start, ziel);
                    repaint();
                }
            };
            addMouseListener(maus);
            addFocusListener(new java.awt.event.FocusAdapter() {
                @Override
                public void focusGained(java.awt.event.FocusEvent ereignis) {
                    fokusSichtbar = ereignis.getCause() == java.awt.event.FocusEvent.Cause.TRAVERSAL_FORWARD ||
                        ereignis.getCause() == java.awt.event.FocusEvent.Cause.TRAVERSAL_BACKWARD;
                    repaint();
                }

                @Override
                public void focusLost(java.awt.event.FocusEvent ereignis) { repaint(); }
            });
            taste(KeyEvent.VK_LEFT, "links", () -> bewegeTastatur(0, -1));
            taste(KeyEvent.VK_RIGHT, "rechts", () -> bewegeTastatur(0, 1));
            taste(KeyEvent.VK_UP, "oben", () -> bewegeTastatur(-1, 0));
            taste(KeyEvent.VK_DOWN, "unten", () -> bewegeTastatur(1, 0));
            taste(KeyEvent.VK_SPACE, "waehlen", () -> steuerung.waehleFeld(tastaturFeld));
            taste(KeyEvent.VK_ENTER, "spielen", () -> steuerung.waehleFeld(tastaturFeld));
            taste(KeyEvent.VK_ESCAPE, "abbrechen", steuerung::entferneBrettAuswahl);
        }

        @Override
        public javax.accessibility.AccessibleContext getAccessibleContext() {
            if (accessibleContext == null) {
                accessibleContext = new AccessibleJComponent() {
                    private static final long serialVersionUID = 1L;
                };
                accessibleContext.setAccessibleName("Schachbrett");
                accessibleContext.setAccessibleDescription(
                    "Pfeiltasten bewegen die Auswahl, Eingabe oder Leertaste wählt ein Feld.");
            }
            return accessibleContext;
        }

        void vorschau() {
            stellung = SchachStellung.start();
            letzterZug = null;
            auswahl = -1;
            mausStart = -1;
            java.util.Arrays.fill(markiert, false);
            gedreht = false;
            bedienbar = false;
            setFocusable(false);
            setCursor(Cursor.getDefaultCursor());
            repaint();
        }

        void aktualisiere(Spielbild bild) {
            stellung = bild.partie().stellung();
            letzterZug = bild.partie().letzterZug();
            auswahl = bild.auswahl();
            java.util.Arrays.fill(markiert, false);
            for (SchachStellung.Zug zug : bild.ziele()) markiert[zug.nach()] = true;
            gedreht = bild.gedreht();
            bedienbar = bild.bedienbar();
            setFocusable(true);
            setCursor(Cursor.getPredefinedCursor(bedienbar ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
            repaint();
        }

        private void taste(int code, String name, Runnable aktion) {
            getInputMap().put(KeyStroke.getKeyStroke(code, 0), name);
            getActionMap().put(name, new AbstractAction() {
                private static final long serialVersionUID = 1L;

                @Override
                public void actionPerformed(ActionEvent ereignis) { aktion.run(); }
            });
        }

        private void bewegeTastatur(int dy, int dx) {
            int anzeige = gedreht ? 63 - tastaturFeld : tastaturFeld;
            int y = Math.max(0, Math.min(7, anzeige / 8 + dy));
            int x = Math.max(0, Math.min(7, anzeige % 8 + dx));
            tastaturFeld = gedreht ? 63 - (y * 8 + x) : y * 8 + x;
            fokusSichtbar = true;
            repaint();
        }

        private int getroffen(MouseEvent ereignis) {
            int kachel = kachelGroesse();
            int x = ereignis.getX() - startX(kachel);
            int y = ereignis.getY() - startY(kachel);
            if (kachel <= 0 || x < 0 || y < 0 || x >= 8 * kachel || y >= 8 * kachel) return -1;
            int nummer = y / kachel * 8 + x / kachel;
            return gedreht ? 63 - nummer : nummer;
        }

        private int kachelGroesse() { return (Math.min(getWidth(), getHeight()) - KOORDINATENRAND) / 8; }
        private int startX(int kachel) { return (getWidth() - 8 * kachel + 16) / 2; }
        private int startY(int kachel) { return (getHeight() - 8 * kachel - 16) / 2; }

        @Override
        protected void paintComponent(Graphics grafik) {
            super.paintComponent(grafik);
            int kachel = kachelGroesse();
            if (stellung == null || kachel <= 0) return;
            int links = startX(kachel), oben = startY(kachel);
            Graphics2D g = (Graphics2D) grafik.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setColor(RAHMEN);
            g.drawRect(links - 1, oben - 1, 8 * kachel + 1, 8 * kachel + 1);
            int koenigImSchach = stellung.imSchach(stellung.weissAmZug()) ?
                stellung.koenig(stellung.weissAmZug()) : -1;
            for (int anzeige = 0; anzeige < 64; anzeige++) {
                int zeile = anzeige / 8, spalte = anzeige % 8;
                int feld = gedreht ? 63 - anzeige : anzeige;
                int x = links + spalte * kachel, y = oben + zeile * kachel;
                boolean hell = (zeile + spalte) % 2 == 0;
                Color farbe = hell ? HELL : DUNKEL;
                if (letzterZug != null && (letzterZug.von() == feld || letzterZug.nach() == feld)) {
                    farbe = hell ? LETZTER_HELL : LETZTER_DUNKEL;
                }
                if (feld == auswahl) farbe = AKZENT;
                if (feld == koenigImSchach) farbe = SCHACH;
                g.setColor(farbe);
                g.fillRect(x, y, kachel, kachel);

                int figur = stellung.figur(feld);
                if (figur != 0) {
                    int rand = Math.max(0, kachel / 32);
                    int groesse = kachel - 2 * rand;
                    g.drawImage(FigurenBilder.bild(figur), x + rand, y + rand, groesse, groesse, null);
                }
                if (markiert[feld]) zeichneZiel(g, x, y, kachel, figur != 0);
                if (fokusSichtbar && hasFocus() && feld == tastaturFeld) {
                    g.setColor(HINTERGRUND);
                    g.setStroke(new BasicStroke(2));
                    g.drawRect(x + 3, y + 3, kachel - 7, kachel - 7);
                }
            }
            zeichneKoordinaten(g, links, oben, kachel);
            g.dispose();
        }

        private void zeichneZiel(Graphics2D g, int x, int y, int kachel, boolean besetzt) {
            g.setColor(ZIEL);
            if (besetzt) {
                int rand = Math.max(2, kachel / 14);
                g.setStroke(new BasicStroke(Math.max(2, kachel / 17f)));
                g.drawOval(x + rand, y + rand, kachel - 2 * rand, kachel - 2 * rand);
            } else {
                int punkt = Math.max(4, kachel / 4);
                g.fillOval(x + (kachel - punkt) / 2, y + (kachel - punkt) / 2, punkt, punkt);
            }
        }

        private void zeichneKoordinaten(Graphics2D g, int links, int oben, int kachel) {
            g.setFont(font(Math.min(13, Math.max(10, kachel / 4)), true));
            g.setColor(NEBEN);
            FontMetrics breite = g.getFontMetrics();
            for (int i = 0; i < 8; i++) {
                String spalte = String.valueOf((char) (gedreht ? 'h' - i : 'a' + i));
                String reihe = Integer.toString(gedreht ? i + 1 : 8 - i);
                g.drawString(spalte, links + i * kachel + (kachel - breite.stringWidth(spalte)) / 2,
                    oben + 8 * kachel + 16);
                g.drawString(reihe, links - breite.stringWidth(reihe) - 7,
                    oben + i * kachel + (kachel + breite.getAscent() - breite.getDescent()) / 2);
            }
        }
    }

}
