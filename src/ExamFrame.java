import java.awt.*;
import java.awt.event.*;
import java.sql.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.swing.*;
import javax.swing.border.*;

/**
 * Exam screen — dark themed. Full-screen timed examination.
 */
public class ExamFrame extends JFrame {

    // ── Dark Palette ──────────────────────────────────────────────────────────
    private static final Color BG_APP      = new Color(15,  17,  23);
    private static final Color BG_CARD     = new Color(26,  29,  46);
    private static final Color BG_CARD2    = new Color(37,  40,  64);
    private static final Color ACCENT      = new Color(77,  142, 247);
    private static final Color ACCENT_SUB  = new Color(77,  142, 247, 40);
    private static final Color TEXT_PRI    = new Color(226, 232, 240);
    private static final Color TEXT_MUT    = new Color(148, 163, 184);
    private static final Color BORDER      = new Color(45,  49,  84);
    private static final Color DANGER      = new Color(239, 68,  68);
    private static final Color EMERALD     = new Color(16, 185, 129);

    private final int    assessmentId;
    private final String studentName;
    private int          studentId = -1;

    private String  assessmentTitle = "Assessment";
    private int     durationMinutes = 30;
    private boolean randomize       = false;
    private int     targetCount     = 0;

    private final List<QuestionItem> questions = new ArrayList<>();
    private int   currentIndex = 0;
    private int   timeLeft;
    private Timer timer;
    private boolean submitted = false;
    private long    startedAtMillis;

    // UI refs
    private JLabel questionNumberLabel;
    private JLabel questionTextLabel;
    private JLabel timerLabel;
    private JLabel progressTextLabel;
    private JProgressBar progressBar;
    private OptionCard cardA, cardB, cardC, cardD;
    private JButton prevBtn, nextBtn, clearBtn, submitBtn;

    public ExamFrame(String studentName, int assessmentId, String title, int durationMinutes) {
        super("AssessPro – Examination");
        this.assessmentId    = assessmentId;
        this.studentName     = studentName;
        this.assessmentTitle = title;
        this.durationMinutes = durationMinutes;
        UIUtils.setWindowIcon(this);
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                int result = JOptionPane.showConfirmDialog(
                    ExamFrame.this,
                    "Are you sure you want to exit? Your progress will not be saved.",
                    "Exit Exam",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE
                );
                if (result == JOptionPane.YES_OPTION) {
                    if (timer != null) timer.stop();
                    dispose();
                    new StudentDashboardFrame(studentName).setVisible(true);
                }
            }
        });
    }

    @Override
    public void setVisible(boolean visible) {
        if (!visible) { super.setVisible(false); return; }

        boolean loaded = loadAssessmentAndQuestions();
        if (!loaded || questions.isEmpty()) {
            JOptionPane.showMessageDialog(null,
                "No questions are available for this assessment. Returning to dashboard.",
                "Exam Unavailable", JOptionPane.ERROR_MESSAGE);
            new StudentDashboardFrame(studentName).setVisible(true);
            return;
        }

        startedAtMillis = System.currentTimeMillis();
        buildUI();
        super.setVisible(true);
        setExtendedState(JFrame.MAXIMIZED_BOTH);
        showQuestion();
        startTimer();
    }

    private void buildUI() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(BG_APP);
        setContentPane(root);

        // Header
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(BG_CARD);
        header.setBorder(new CompoundBorder(
            new MatteBorder(0, 0, 1, 0, BORDER),
            new EmptyBorder(12, 36, 12, 36)
        ));

        JLabel logo = new JLabel("AssessPro");
        logo.setFont(new Font("Segoe UI", Font.BOLD, 22));
        logo.setForeground(ACCENT);

        JLabel titleLabel = new JLabel("  |  " + assessmentTitle);
        titleLabel.setFont(new Font("Segoe UI", Font.PLAIN, 15));
        titleLabel.setForeground(TEXT_MUT);

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        left.setOpaque(false);
        left.add(logo);
        left.add(titleLabel);

        // Center: Live Progress Bar & Counter
        JPanel centerProgress = new JPanel();
        centerProgress.setOpaque(false);
        centerProgress.setLayout(new BoxLayout(centerProgress, BoxLayout.Y_AXIS));

        progressTextLabel = new JLabel("0 of " + questions.size() + " Answered (0%)");
        progressTextLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
        progressTextLabel.setForeground(TEXT_MUT);
        progressTextLabel.setAlignmentX(Component.CENTER_ALIGNMENT);

        progressBar = new JProgressBar(0, Math.max(1, questions.size()));
        progressBar.setValue(0);
        progressBar.setPreferredSize(new Dimension(240, 7));
        progressBar.setMaximumSize(new Dimension(280, 7));
        progressBar.setForeground(EMERALD);
        progressBar.setBackground(BG_CARD2);
        progressBar.setBorder(null);
        progressBar.setAlignmentX(Component.CENTER_ALIGNMENT);

        centerProgress.add(progressTextLabel);
        centerProgress.add(Box.createVerticalStrut(4));
        centerProgress.add(progressBar);

        // Right: Sleek Timer Badge
        timerLabel = new JLabel(formatTime(timeLeft)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(getBackground());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        timerLabel.setFont(new Font("Segoe UI", Font.BOLD, 17));
        timerLabel.setForeground(ACCENT);
        timerLabel.setOpaque(false);
        timerLabel.setBackground(BG_CARD2);
        timerLabel.setBorder(new EmptyBorder(7, 18, 7, 18));

        header.add(left, BorderLayout.WEST);
        header.add(centerProgress, BorderLayout.CENTER);
        header.add(timerLabel, BorderLayout.EAST);
        root.add(header, BorderLayout.NORTH);

        // Question card
        JPanel questionCard = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(getBackground());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 16, 16);
                g2.setColor(BORDER);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 16, 16);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        questionCard.setOpaque(false);
        questionCard.setBackground(BG_CARD);
        questionCard.setLayout(new BoxLayout(questionCard, BoxLayout.Y_AXIS));
        questionCard.setBorder(new EmptyBorder(32, 40, 32, 40));

        questionNumberLabel = new JLabel();
        questionNumberLabel.setFont(new Font("Segoe UI", Font.BOLD, 13));
        questionNumberLabel.setForeground(ACCENT);
        questionNumberLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        questionTextLabel = new JLabel();
        questionTextLabel.setFont(new Font("Segoe UI", Font.BOLD, 20));
        questionTextLabel.setForeground(TEXT_PRI);
        questionTextLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        cardA = new OptionCard('A');
        cardB = new OptionCard('B');
        cardC = new OptionCard('C');
        cardD = new OptionCard('D');

        questionCard.add(questionNumberLabel);
        questionCard.add(Box.createVerticalStrut(14));
        questionCard.add(questionTextLabel);
        questionCard.add(Box.createVerticalStrut(24));
        questionCard.add(cardA); questionCard.add(Box.createVerticalStrut(10));
        questionCard.add(cardB); questionCard.add(Box.createVerticalStrut(10));
        questionCard.add(cardC); questionCard.add(Box.createVerticalStrut(10));
        questionCard.add(cardD);

        JPanel center = new JPanel(new GridBagLayout());
        center.setBackground(BG_APP);
        center.setBorder(new EmptyBorder(24, 40, 10, 40));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.BOTH;
        gbc.weightx = 1; gbc.weighty = 1;
        questionCard.setMaximumSize(new Dimension(920, Integer.MAX_VALUE));
        center.add(questionCard, gbc);
        root.add(center, BorderLayout.CENTER);

        // Navigation footer
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.CENTER, 14, 16));
        footer.setBackground(BG_APP);

        prevBtn   = navBtn("← PREVIOUS", BG_CARD2, TEXT_PRI);
        clearBtn  = navBtn("CLEAR SELECTION", BG_CARD2, TEXT_MUT);
        nextBtn   = navBtn("NEXT →",     ACCENT,   Color.WHITE);
        submitBtn = navBtn("SUBMIT EXAM", DANGER,   Color.WHITE);

        prevBtn.addActionListener(e -> showPrevious());
        clearBtn.addActionListener(e -> clearCurrentSelection());
        nextBtn.addActionListener(e -> showNext());
        submitBtn.addActionListener(e -> confirmSubmit());

        footer.add(prevBtn);
        footer.add(clearBtn);
        footer.add(nextBtn);
        footer.add(Box.createHorizontalStrut(16));
        footer.add(submitBtn);
        root.add(footer, BorderLayout.SOUTH);
    }

    private class OptionCard extends JPanel {
        private final char key;
        private String text = "";
        private boolean selected = false;
        private boolean hover = false;

        OptionCard(char key) {
            this.key = key;
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setAlignmentX(Component.LEFT_ALIGNMENT);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 52));
            setPreferredSize(new Dimension(800, 52));

            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = false;
                    repaint();
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    selectOption(key);
                }
            });
        }

        void setTextContent(String txt) {
            this.text = txt != null ? txt : "";
            repaint();
        }

        void setSelectedState(boolean sel) {
            this.selected = sel;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int w = getWidth();
            int h = getHeight();

            // Background fill
            if (selected) {
                g2.setColor(ACCENT_SUB);
            } else if (hover) {
                g2.setColor(BG_CARD2);
            } else {
                g2.setColor(new Color(20, 23, 38));
            }
            g2.fillRoundRect(1, 1, w - 2, h - 2, 10, 10);

            // Border
            if (selected) {
                g2.setColor(ACCENT);
                g2.setStroke(new BasicStroke(1.8f));
            } else if (hover) {
                g2.setColor(new Color(90, 98, 140));
                g2.setStroke(new BasicStroke(1.0f));
            } else {
                g2.setColor(BORDER);
                g2.setStroke(new BasicStroke(1.0f));
            }
            g2.drawRoundRect(1, 1, w - 3, h - 3, 10, 10);

            // Option Letter Badge (A, B, C, D)
            int badgeSize = 28;
            int badgeX = 16;
            int badgeY = (h - badgeSize) / 2;

            if (selected) {
                g2.setColor(ACCENT);
                g2.fillRoundRect(badgeX, badgeY, badgeSize, badgeSize, 8, 8);
                g2.setColor(Color.WHITE);
            } else {
                g2.setColor(BG_CARD2);
                g2.fillRoundRect(badgeX, badgeY, badgeSize, badgeSize, 8, 8);
                g2.setColor(TEXT_MUT);
            }
            g2.setFont(new Font("Segoe UI", Font.BOLD, 13));
            FontMetrics fmBadge = g2.getFontMetrics();
            String keyStr = String.valueOf(key);
            int kx = badgeX + (badgeSize - fmBadge.stringWidth(keyStr)) / 2;
            int ky = badgeY + (badgeSize - fmBadge.getHeight()) / 2 + fmBadge.getAscent();
            g2.drawString(keyStr, kx, ky);

            // Option Text
            g2.setFont(new Font("Segoe UI", selected ? Font.BOLD : Font.PLAIN, 15));
            g2.setColor(selected ? Color.WHITE : TEXT_PRI);
            FontMetrics fmText = g2.getFontMetrics();
            int tx = badgeX + badgeSize + 14;
            int ty = (h - fmText.getHeight()) / 2 + fmText.getAscent();
            
            // Clip long text gracefully
            int maxTextW = w - tx - (selected ? 110 : 20);
            String displayTxt = text;
            if (fmText.stringWidth(displayTxt) > maxTextW) {
                while (displayTxt.length() > 3 && fmText.stringWidth(displayTxt + "...") > maxTextW) {
                    displayTxt = displayTxt.substring(0, displayTxt.length() - 1);
                }
                displayTxt += "...";
            }
            g2.drawString(displayTxt, tx, ty);

            // Selected checkmark badge on the far right
            if (selected) {
                g2.setColor(ACCENT);
                g2.setFont(new Font("Segoe UI", Font.BOLD, 12));
                String selTag = "Selected ✓";
                FontMetrics fmTag = g2.getFontMetrics();
                int tagX = w - fmTag.stringWidth(selTag) - 20;
                int tagY = (h - fmTag.getHeight()) / 2 + fmTag.getAscent();
                g2.drawString(selTag, tagX, tagY);
            }

            g2.dispose();
        }
    }

    private void selectOption(char optKey) {
        if (questions.isEmpty()) return;
        QuestionItem q = questions.get(currentIndex);
        q.selected = optKey;
        updateOptionCardsSelection();
        updateProgressBar();
    }

    private void clearCurrentSelection() {
        if (questions.isEmpty()) return;
        QuestionItem q = questions.get(currentIndex);
        q.selected = ' ';
        updateOptionCardsSelection();
        updateProgressBar();
    }

    private void updateOptionCardsSelection() {
        if (questions.isEmpty()) return;
        QuestionItem q = questions.get(currentIndex);
        cardA.setSelectedState(q.selected == 'A');
        cardB.setSelectedState(q.selected == 'B');
        cardC.setSelectedState(q.selected == 'C');
        cardD.setSelectedState(q.selected == 'D');
    }

    private void updateProgressBar() {
        int answered = (int) questions.stream().filter(q -> q.selected != ' ').count();
        int total = questions.size();
        int pct = total > 0 ? (int) Math.round((answered * 100.0) / total) : 0;
        progressBar.setValue(answered);
        progressTextLabel.setText(answered + " of " + total + " Answered (" + pct + "%)");
        if (pct >= 100) {
            progressBar.setForeground(EMERALD);
            progressTextLabel.setForeground(EMERALD);
        } else {
            progressBar.setForeground(ACCENT);
            progressTextLabel.setForeground(TEXT_MUT);
        }
    }

    private JButton navBtn(String text, Color bg, Color fg) {
        JButton btn = new JButton(text) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(getBackground());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        btn.setFont(new Font("Segoe UI", Font.BOLD, 13));
        btn.setBackground(bg);
        btn.setForeground(fg);
        btn.setFocusPainted(false);
        btn.setBorderPainted(false);
        btn.setContentAreaFilled(false);
        btn.setOpaque(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setBorder(new EmptyBorder(10, 22, 10, 22));
        return btn;
    }

    private void showQuestion() {
        if (questions.isEmpty()) return;
        QuestionItem q = questions.get(currentIndex);
        questionNumberLabel.setText("QUESTION " + (currentIndex + 1) + " OF " + questions.size() +
                "  (" + q.marks + (q.marks == 1 ? " mark)" : " marks)"));
        questionTextLabel.setText("<html><div style='width:780px'>" + q.text + "</div></html>");
        cardA.setTextContent(q.optA);
        cardB.setTextContent(q.optB);
        cardC.setTextContent(q.optC);
        cardD.setTextContent(q.optD);
        updateOptionCardsSelection();
        updateProgressBar();
        prevBtn.setEnabled(currentIndex > 0);
        nextBtn.setEnabled(currentIndex < questions.size() - 1);
    }

    private void saveCurrentAnswer() {
        // Selection is maintained automatically in real-time by selectOption()
    }

    private void showNext()     { saveCurrentAnswer(); if (currentIndex < questions.size() - 1) { currentIndex++; showQuestion(); } }
    private void showPrevious() { saveCurrentAnswer(); if (currentIndex > 0) { currentIndex--; showQuestion(); } }

    private void confirmSubmit() {
        saveCurrentAnswer();
        int unanswered = (int) questions.stream().filter(q -> q.selected == ' ').count();
        String msg = unanswered > 0
            ? "You have " + unanswered + " unanswered question(s). Submit anyway?"
            : "Are you sure you want to submit your exam?";
        int r = JOptionPane.showConfirmDialog(this, msg, "Submit Exam", JOptionPane.YES_NO_OPTION);
        if (r == JOptionPane.YES_OPTION) submitExam();
    }

    private void submitExam() {
        if (submitted) return;
        submitted = true;
        if (timer != null) timer.stop();
        submitBtn.setEnabled(false); prevBtn.setEnabled(false); nextBtn.setEnabled(false);
        saveCurrentAnswer();

        int totalScore = 0, totalMarks = 0, correctCount = 0;
        for (QuestionItem q : questions) {
            totalMarks += q.marks;
            if (q.selected != ' ' && Character.toUpperCase(q.selected) == Character.toUpperCase(q.correct)) {
                totalScore += q.marks;
                correctCount++;
            }
        }

        saveExamResults(totalScore, totalMarks);

        final int fs = totalScore, fm = totalMarks, fc = correctCount;
        SwingUtilities.invokeLater(() -> {
            dispose();
            new ResultFrame(fs, fm, fc, questions.size(), studentName, assessmentTitle).setVisible(true);
        });
    }

    private void saveExamResults(int totalScore, int totalMarks) {
        if (studentId <= 0) studentId = lookupStudentId();
        if (studentId <= 0) return;

        String insertAttempt = "INSERT INTO exam_attempts (assessment_id, student_id, started_at, submitted_at, score, total_marks, status) VALUES (?, ?, ?, NOW(), ?, ?, 'COMPLETED')";
        String insertAnswer  = "INSERT INTO student_answers (attempt_id, question_id, selected_option, is_correct, marks_awarded) VALUES (?, ?, ?, ?, ?)";

        try (Connection con = DatabaseConnection.getConnection()) {
            con.setAutoCommit(false);
            int attemptId = -1;
            try (PreparedStatement ps = con.prepareStatement(insertAttempt, Statement.RETURN_GENERATED_KEYS)) {
                ps.setInt(1, assessmentId); ps.setInt(2, studentId);
                ps.setTimestamp(3, new Timestamp(startedAtMillis));
                ps.setInt(4, totalScore); ps.setInt(5, totalMarks);
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) attemptId = keys.getInt(1);
                }
            }
            if (attemptId > 0) {
                try (PreparedStatement ps = con.prepareStatement(insertAnswer)) {
                    for (QuestionItem q : questions) {
                        ps.setInt(1, attemptId); ps.setInt(2, q.id);
                        if (q.selected == ' ') ps.setNull(3, Types.CHAR);
                        else ps.setString(3, String.valueOf(q.selected));
                        boolean correct = q.selected != ' ' && Character.toUpperCase(q.selected) == Character.toUpperCase(q.correct);
                        ps.setBoolean(4, correct);
                        ps.setInt(5, correct ? q.marks : 0);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
            }
            con.commit();
        } catch (SQLException ex) { ex.printStackTrace(); }
    }

    private void startTimer() {
        timer = new Timer(1000, e -> {
            if (timeLeft <= 0) {
                ((Timer) e.getSource()).stop();
                JOptionPane.showMessageDialog(this, "Time is up! Your exam will be submitted now.", "Time Up", JOptionPane.WARNING_MESSAGE);
                submitExam();
                return;
            }
            timeLeft--;
            timerLabel.setText(formatTime(timeLeft));
            if (timeLeft == 300) {
                // 5-minute warning — amber persistent toast (8 seconds)
                ToastNotification.showPersistent(this,
                    "Only 5 minutes remaining — review your answers!",
                    ToastNotification.Type.WARNING, 8000);
            } else if (timeLeft == 120) {
                // 2-minute warning — red persistent toast (8 seconds)
                ToastNotification.showPersistent(this,
                    "Only 2 minutes remaining — submit soon!",
                    ToastNotification.Type.ERROR, 8000);
            } else if (timeLeft == 60) {
                ToastNotification.show(this, "Final 60 seconds remaining!", ToastNotification.Type.ERROR);
            }
            if (timeLeft <= 60) {
                timerLabel.setForeground(DANGER);
                timerLabel.setBackground(new Color(60, 20, 20));
            }
        });
        timer.start();
    }

    private String formatTime(int seconds) {
        int h = seconds / 3600, m = (seconds % 3600) / 60, s = seconds % 60;
        return h > 0 ? String.format("%02d:%02d:%02d", h, m, s) : String.format("%02d:%02d", m, s);
    }

    private boolean loadAssessmentAndQuestions() {
        try (Connection con = DatabaseConnection.getConnection()) {
            String sql1 = "SELECT title, duration_minutes, randomize_questions, question_count FROM assessments WHERE assessment_id = ?";
            try (PreparedStatement ps = con.prepareStatement(sql1)) {
                ps.setInt(1, assessmentId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return false;
                    assessmentTitle = rs.getString("title");
                    durationMinutes = Math.max(1, rs.getInt("duration_minutes"));
                    randomize       = rs.getBoolean("randomize_questions");
                    targetCount     = rs.getInt("question_count");
                    timeLeft        = durationMinutes * 60;
                }
            }
            String sql2 = "SELECT user_id FROM users WHERE username = ?";
            try (PreparedStatement ps = con.prepareStatement(sql2)) {
                ps.setString(1, studentName);
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) studentId = rs.getInt(1); }
            }
            String sql3 = "SELECT question_id, question_text, option_a, option_b, option_c, option_d, correct_option, marks FROM questions WHERE assessment_id = ? ORDER BY question_id";
            try (PreparedStatement ps = con.prepareStatement(sql3)) {
                ps.setInt(1, assessmentId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String corr = rs.getString("correct_option");
                        char correctChar = (corr != null && !corr.isEmpty()) ? corr.charAt(0) : 'A';
                        questions.add(new QuestionItem(rs.getInt("question_id"),
                                rs.getString("question_text"), rs.getString("option_a"),
                                rs.getString("option_b"),      rs.getString("option_c"),
                                rs.getString("option_d"),      correctChar, rs.getInt("marks")));
                    }
                }
            }
            if (questions.isEmpty()) return false;
            if (randomize) Collections.shuffle(questions);
            if (targetCount > 0 && questions.size() > targetCount)
                questions.subList(targetCount, questions.size()).clear();
            return true;
        } catch (SQLException ex) { ex.printStackTrace(); return false; }
    }

    private int lookupStudentId() {
        try (Connection con = DatabaseConnection.getConnection();
             PreparedStatement ps = con.prepareStatement("SELECT user_id FROM users WHERE username = ?")) {
            ps.setString(1, studentName);
            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) return rs.getInt(1); }
        } catch (SQLException ex) { ex.printStackTrace(); }
        return -1;
    }

    private static class QuestionItem {
        final int id, marks;
        final String text, optA, optB, optC, optD;
        final char correct;
        char selected = ' ';

        QuestionItem(int id, String text, String optA, String optB, String optC, String optD, char correct, int marks) {
            this.id = id; this.text = text; this.optA = optA; this.optB = optB;
            this.optC = optC; this.optD = optD; this.correct = correct; this.marks = marks;
        }
    }
}
