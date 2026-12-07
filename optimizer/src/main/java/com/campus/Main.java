package com.campus;

import com.campus.BookingService.UserSession;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

public class Main extends JFrame {
    private static final String ADMIN_INVITE_CODE = "SRMAP-ADMIN";

    private final BookingService bookingService;
    private final UserSession currentUser;
    private final DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private JTable venueTable;
    private DefaultTableModel venueTableModel;
    private JTable bookingTable;
    private DefaultTableModel bookingTableModel;
    private JLabel energyStatsLabel;

    private JComboBox<String> modeCombo;
    private JComboBox<String> eventTypeCombo;
    private JTextField attendeesField;
    private JTextField manualVenueIdField;
    private JTextField startField;
    private JTextField endField;
    private JTextField purposeField;
    private JTextArea outputConsole;

    public Main(BookingService bookingService, UserSession session) {
        this.bookingService = bookingService;
        this.currentUser = session;

        String roleTag = session.isAdmin() ? "[BOOKING MANAGER & ADMIN CONSOLE]" : "[CAMPUS USER BOOKING PORTAL]";
        setTitle("EcoCAMPUS — " + roleTag + " — " + session.fullName);
        setSize(1120, 730);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout(12, 12));

        // --- TOP HEADER ---
        JPanel headerPanel = new JPanel(new BorderLayout());
        headerPanel.setBackground(session.isAdmin() ? new Color(55, 20, 40) : new Color(18, 32, 47));
        headerPanel.setBorder(new EmptyBorder(14, 20, 14, 20));

        JPanel titleGroup = new JPanel(new GridLayout(2, 1, 0, 4));
        titleGroup.setOpaque(false);

        JLabel titleLabel = new JLabel(session.isAdmin()
                ? "EcoCAMPUS — Booking Management & Energy Oversight Console"
                : "EcoCAMPUS — Smart Venue Booking Portal");
        titleLabel.setForeground(Color.WHITE);
        titleLabel.setFont(new Font("SansSerif", Font.BOLD, 19));

        JLabel subtitleLabel = new JLabel("Signed in as: " + session.fullName + " (" + session.role + ")  |  " +
                (session.isAdmin() ? "Full Edit, Approval, Revocation & Energy Audit Privileges" : "Smart Venue Allocation & Personal Reservations"));
        subtitleLabel.setForeground(new Color(144, 202, 249));
        subtitleLabel.setFont(new Font("SansSerif", Font.PLAIN, 12));

        titleGroup.add(titleLabel);
        titleGroup.add(subtitleLabel);

        JPanel rightHeaderControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 4));
        rightHeaderControls.setOpaque(false);

        energyStatsLabel = new JLabel();
        energyStatsLabel.setForeground(new Color(129, 199, 132));
        energyStatsLabel.setFont(new Font("SansSerif", Font.BOLD, 13));
        updateEnergyHeader();

        JButton syncMobileBtn = new JButton("Sync to Mobile");
        syncMobileBtn.addActionListener(e -> {
            new Thread(bookingService::syncExistingBookingsToMobile).start();
            logToConsole("📱 Syncing all active MySQL bookings to Expo Go mobile monitor...");
        });

        JButton switchPortalBtn = new JButton("Logout / Switch Portal");
        switchPortalBtn.addActionListener(e -> {
            dispose();
            showPortalLauncher(bookingService);
        });

        rightHeaderControls.add(energyStatsLabel);
        rightHeaderControls.add(syncMobileBtn);
        rightHeaderControls.add(switchPortalBtn);

        headerPanel.add(titleGroup, BorderLayout.WEST);
        headerPanel.add(rightHeaderControls, BorderLayout.EAST);
        add(headerPanel, BorderLayout.NORTH);

        // --- CENTER SPLIT ---
        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        splitPane.setDividerLocation(600);
        splitPane.setBorder(new EmptyBorder(0, 12, 0, 12));

        JTabbedPane leftTabs = new JTabbedPane();

        // Tab 1: Venues Table
        JPanel venuesTab = new JPanel(new BorderLayout(8, 8));
        String[] venueCols = {"ID", "Venue Name", "Type", "Building", "Capacity", "Power"};
        venueTableModel = new DefaultTableModel(venueCols, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        venueTable = new JTable(venueTableModel);
        venueTable.setRowHeight(24);
        venuesTab.add(new JScrollPane(venueTable), BorderLayout.CENTER);

        JButton refreshVenuesBtn = new JButton("Refresh Venues");
        refreshVenuesBtn.addActionListener(e -> loadVenuesIntoTable());
        venuesTab.add(refreshVenuesBtn, BorderLayout.SOUTH);

        // Tab 2: Bookings Management / My Bookings
        JPanel bookingsTab = new JPanel(new BorderLayout(8, 8));
        String[] bookingCols = {"ID", "Booked By", "Venue", "Start", "End", "Purpose", "Status"};
        bookingTableModel = new DefaultTableModel(bookingCols, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        bookingTable = new JTable(bookingTableModel);
        bookingTable.setRowHeight(24);
        bookingTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        bookingsTab.add(new JScrollPane(bookingTable), BorderLayout.CENTER);

        JPanel bookingActionControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        JButton refreshBookingsBtn = new JButton("Refresh");
        refreshBookingsBtn.addActionListener(e -> loadBookingsIntoTable());
        bookingActionControls.add(refreshBookingsBtn);

        if (session.isAdmin()) {
            JButton editBookingBtn = new JButton("Edit / Reschedule Selected");
            editBookingBtn.setBackground(new Color(25, 118, 210));
            editBookingBtn.setForeground(Color.WHITE);
            editBookingBtn.setOpaque(true);
            editBookingBtn.setBorderPainted(false);
            editBookingBtn.setFont(new Font("SansSerif", Font.BOLD, 12));
            editBookingBtn.addActionListener(e -> handleAdminEditAction());
            bookingActionControls.add(editBookingBtn);
        }

        JButton cancelSelectedBtn = new JButton(session.isAdmin() ? "Revoke Booking" : "Cancel My Booking");
        cancelSelectedBtn.setBackground(new Color(198, 40, 40));
        cancelSelectedBtn.setForeground(Color.WHITE);
        cancelSelectedBtn.setOpaque(true);
        cancelSelectedBtn.setBorderPainted(false);
        cancelSelectedBtn.setFont(new Font("SansSerif", Font.BOLD, 12));
        cancelSelectedBtn.addActionListener(e -> handleCancelAction());
        bookingActionControls.add(cancelSelectedBtn);

        bookingsTab.add(bookingActionControls, BorderLayout.SOUTH);

        if (session.isAdmin()) {
            leftTabs.addTab("All Campus Bookings (Manage & Edit)", bookingsTab);
            leftTabs.addTab("Campus Venues Directory", venuesTab);
        } else {
            leftTabs.addTab("1. Campus Venues", venuesTab);
            leftTabs.addTab("2. My Bookings (Cancel)", bookingsTab);
        }

        // Right Panel: Smart Booking Form
        JPanel rightPanel = new JPanel(new GridBagLayout());
        rightPanel.setBorder(BorderFactory.createTitledBorder(
                session.isAdmin() ? "Create Booking on Behalf of Campus" : "Book a Campus Venue"));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 8, 6, 8);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        modeCombo = new JComboBox<>(new String[]{
            "Smart Auto-Assign (By Event & Headcount)",
            "Manual Venue Selection (By Venue ID)"
        });
        eventTypeCombo = new JComboBox<>(new String[]{
            "Hackathon / Coding Marathon",
            "Summit / Mega Conference",
            "Seminar / Guest Lecture",
            "Workshop / Hands-on Lab",
            "Regular Class / Club Meet"
        });
        attendeesField = new JTextField("180");
        manualVenueIdField = new JTextField("1");
        manualVenueIdField.setEnabled(false);

        startField = new JTextField("2026-11-22 10:00");
        endField = new JTextField("2026-11-22 14:00");
        purposeField = new JTextField("AI & Big Data Summit");

        modeCombo.addActionListener(e -> manualVenueIdField.setEnabled(modeCombo.getSelectedIndex() == 1));

        int row = 0;
        addFormRow(rightPanel, gbc, row++, "Allocation Mode:", modeCombo);
        addFormRow(rightPanel, gbc, row++, "Event Category:", eventTypeCombo);
        addFormRow(rightPanel, gbc, row++, "Expected Attendees:", attendeesField);
        addFormRow(rightPanel, gbc, row++, "Manual Venue ID:", manualVenueIdField);
        addFormRow(rightPanel, gbc, row++, "Start (YYYY-MM-DD HH:MM):", startField);
        addFormRow(rightPanel, gbc, row++, "End (YYYY-MM-DD HH:MM):", endField);
        addFormRow(rightPanel, gbc, row++, "Event Title / Purpose:", purposeField);

        JButton bookButton = new JButton("Run Smart Optimizer & Book");
        bookButton.setBackground(new Color(25, 118, 210));
        bookButton.setForeground(Color.WHITE);
        bookButton.setOpaque(true);
        bookButton.setBorderPainted(false);
        bookButton.setFont(new Font("SansSerif", Font.BOLD, 14));
        bookButton.addActionListener(e -> handleBookingAction());

        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.gridwidth = 2;
        gbc.insets = new Insets(14, 8, 6, 8);
        rightPanel.add(bookButton, gbc);

        splitPane.setLeftComponent(leftTabs);
        splitPane.setRightComponent(rightPanel);
        add(splitPane, BorderLayout.CENTER);

        // --- BOTTOM CONSOLE LOG ---
        JPanel consolePanel = new JPanel(new BorderLayout());
        consolePanel.setBorder(new EmptyBorder(0, 12, 12, 12));
        outputConsole = new JTextArea(7, 50);
        outputConsole.setEditable(false);
        outputConsole.setBackground(new Color(24, 24, 28));
        outputConsole.setForeground(new Color(102, 255, 153));
        outputConsole.setFont(new Font("Monospaced", Font.PLAIN, 13));
        outputConsole.setText("Authenticated as " + session.fullName + " [" + session.role + "]. System Ready...\n");

        consolePanel.add(new JScrollPane(outputConsole), BorderLayout.CENTER);
        add(consolePanel, BorderLayout.SOUTH);

        loadVenuesIntoTable();
        loadBookingsIntoTable();
    }

    private void updateEnergyHeader() {
        if (currentUser.isAdmin()) {
            double totalKwh = bookingService.getTotalProjectedEnergyKwh();
            energyStatsLabel.setText(String.format("Total Campus Load: %.2f kWh  |", totalKwh));
        } else {
            energyStatsLabel.setText("Portal: Campus Organizer  |");
        }
    }

    private void addFormRow(JPanel panel, GridBagConstraints gbc, int row, String labelText, JComponent field) {
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.weightx = 0.35;
        panel.add(new JLabel(labelText), gbc);

        gbc.gridx = 1;
        gbc.weightx = 0.65;
        panel.add(field, gbc);
    }

    private void loadVenuesIntoTable() {
        venueTableModel.setRowCount(0);
        for (String[] v : bookingService.getAllVenuesForGUI()) {
            venueTableModel.addRow(v);
        }
    }

    private void loadBookingsIntoTable() {
        bookingTableModel.setRowCount(0);
        for (String[] b : bookingService.getBookingsForRole(currentUser)) {
            bookingTableModel.addRow(b);
        }
        updateEnergyHeader();
    }

    private void handleBookingAction() {
        try {
            String eventCategory = (String) eventTypeCombo.getSelectedItem();
            int attendees = Integer.parseInt(attendeesField.getText().trim());
            LocalDateTime startTime = LocalDateTime.parse(startField.getText().trim(), formatter);
            LocalDateTime endTime = LocalDateTime.parse(endField.getText().trim(), formatter);
            String purpose = purposeField.getText().trim();

            if (purpose.isEmpty()) {
                logToConsole("❌ Please enter an event title/purpose.");
                return;
            }
            if (attendees <= 0) {
                JOptionPane.showMessageDialog(this, "Expected attendees must be at least 1.", "Invalid Headcount", JOptionPane.WARNING_MESSAGE);
                return;
            }

            logToConsole("\n--------------------------------------------------");
            if (modeCombo.getSelectedIndex() == 0) {
                logToConsole("🧠 Running Smart Allocation for " + currentUser.fullName + " ('" + eventCategory + "', " + attendees + " ppl)...");
                String result = bookingService.smartBookVenue(currentUser.userId, eventCategory, attendees, startTime, endTime, purpose);
                logToConsole(result);
            } else {
                int venueId = Integer.parseInt(manualVenueIdField.getText().trim());
                String capacityCheck = bookingService.checkManualVenueCapacity(venueId, attendees);

                if ("NOT_FOUND".equals(capacityCheck)) {
                    JOptionPane.showMessageDialog(this, "Venue ID #" + venueId + " does not exist or is inactive.", "Venue Not Found", JOptionPane.ERROR_MESSAGE);
                    MobileAlertObserver.sendErrorOrWarningAlert("Invalid Venue Selected", "User " + currentUser.fullName + " attempted to book non-existent Venue ID #" + venueId + ".");
                    return;
                } else if (capacityCheck.startsWith("ERROR:")) {
                    logToConsole("❌ " + capacityCheck.substring(6));
                    return;
                } else if (capacityCheck.startsWith("UNDER:")) {
                    String msg = capacityCheck.substring(6);
                    JOptionPane.showMessageDialog(
                        this,
                        "⚠️ INSUFFICIENT CAPACITY!\n\n" + msg + "\n\nPlease choose a larger venue or switch to Smart Auto-Assign.",
                        "Capacity Exceeded — Booking Blocked",
                        JOptionPane.ERROR_MESSAGE
                    );
                    MobileAlertObserver.sendErrorOrWarningAlert("Capacity Limit Blocked", msg);
                    logToConsole("⛔ Blocked Manual Booking: " + msg);
                    return;
                } else if (capacityCheck.startsWith("OVER:")) {
                    String msg = capacityCheck.substring(5);
                    int choice = JOptionPane.showConfirmDialog(
                        this,
                        "⚡ ENERGY EFFICIENCY WARNING (OVERSIZED VENUE)\n\n" + msg,
                        "Too Much Capacity Warning",
                        JOptionPane.YES_NO_OPTION,
                        JOptionPane.WARNING_MESSAGE
                    );
                    if (choice != JOptionPane.YES_OPTION) {
                        logToConsole("⚠️ Manual booking aborted by user to prevent energy waste.");
                        return;
                    }
                    MobileAlertObserver.sendErrorOrWarningAlert(
                        "Oversized Venue Override",
                        "User " + currentUser.fullName + " overrode energy warning for Venue ID #" + venueId + " with only " + attendees + " attendees."
                    );
                }

                logToConsole("📌 Attempting Manual Booking for Venue ID " + venueId + " (" + attendees + " attendees)...");
                bookingService.requestBooking(currentUser.userId, venueId, startTime, endTime, "[" + attendees + " ppl] " + purpose);
                logToConsole("✅ Manual booking request processed.");
            }
            loadBookingsIntoTable();
        } catch (DateTimeParseException ex) {
            logToConsole("❌ Invalid Date Format! Use YYYY-MM-DD HH:MM.");
            MobileAlertObserver.sendErrorOrWarningAlert("Invalid Date Format", "User " + currentUser.fullName + " entered an invalid timestamp format.");
        } catch (NumberFormatException ex) {
            logToConsole("❌ Attendees and Venue ID must be valid numbers.");
        } catch (Exception ex) {
            logToConsole("❌ Error: " + ex.getMessage());
        }
    }

    private void handleAdminEditAction() {
        int selectedRow = bookingTable.getSelectedRow();
        if (selectedRow == -1) {
            JOptionPane.showMessageDialog(this, "Select a booking row in the table first to edit it.", "No Booking Selected", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        int bookingId = Integer.parseInt((String) bookingTableModel.getValueAt(selectedRow, 0));
        String currentStart = (String) bookingTableModel.getValueAt(selectedRow, 3);
        String currentEnd = (String) bookingTableModel.getValueAt(selectedRow, 4);
        String currentPurpose = (String) bookingTableModel.getValueAt(selectedRow, 5);
        String currentStatus = (String) bookingTableModel.getValueAt(selectedRow, 6);

        JTextField editVenueId = new JTextField("1");
        JTextField editStart = new JTextField(currentStart);
        JTextField editEnd = new JTextField(currentEnd);
        JTextField editPurpose = new JTextField(currentPurpose);
        JComboBox<String> editStatus = new JComboBox<>(new String[]{"Approved", "Pending", "Rejected", "Cancelled"});
        editStatus.setSelectedItem(currentStatus);

        JPanel panel = new JPanel(new GridLayout(5, 2, 8, 8));
        panel.add(new JLabel("New Venue ID:")); panel.add(editVenueId);
        panel.add(new JLabel("Start (YYYY-MM-DD HH:MM):")); panel.add(editStart);
        panel.add(new JLabel("End (YYYY-MM-DD HH:MM):")); panel.add(editEnd);
        panel.add(new JLabel("Purpose:")); panel.add(editPurpose);
        panel.add(new JLabel("Booking Status:")); panel.add(editStatus);

        int res = JOptionPane.showConfirmDialog(this, panel, "Admin Edit — Booking #" + bookingId, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res == JOptionPane.OK_OPTION) {
            try {
                int newVenueId = Integer.parseInt(editVenueId.getText().trim());
                LocalDateTime newStart = LocalDateTime.parse(editStart.getText().trim(), formatter);
                LocalDateTime newEnd = LocalDateTime.parse(editEnd.getText().trim(), formatter);
                String newPurpose = editPurpose.getText().trim();
                String newStatus = (String) editStatus.getSelectedItem();

                logToConsole("\n--------------------------------------------------");
                String result = bookingService.updateBookingAsAdmin(bookingId, newVenueId, newStart, newEnd, newPurpose, newStatus);
                logToConsole(result);
                loadBookingsIntoTable();
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Invalid input: " + ex.getMessage(), "Edit Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void handleCancelAction() {
        int selectedRow = bookingTable.getSelectedRow();
        int bookingIdToCancel = -1;

        if (selectedRow != -1) {
            bookingIdToCancel = Integer.parseInt((String) bookingTableModel.getValueAt(selectedRow, 0));
        } else {
            String input = JOptionPane.showInputDialog(this, "Enter Booking ID to cancel:", "Cancel Booking", JOptionPane.QUESTION_MESSAGE);
            if (input == null || input.trim().isEmpty()) return;
            try {
                bookingIdToCancel = Integer.parseInt(input.trim());
            } catch (NumberFormatException e) {
                logToConsole("❌ Invalid Booking ID entered.");
                return;
            }
        }

        int confirm = JOptionPane.showConfirmDialog(
            this,
            "Cancel Booking ID #" + bookingIdToCancel + " and reverse its projected energy log?",
            "Confirm Cancellation",
            JOptionPane.YES_NO_OPTION
        );

        if (confirm == JOptionPane.YES_OPTION) {
            logToConsole("\n--------------------------------------------------");
            String result = bookingService.cancelBooking(bookingIdToCancel);
            logToConsole(result);
            loadBookingsIntoTable();
        }
    }

    private void logToConsole(String message) {
        outputConsole.append(message + "\n");
        outputConsole.setCaretPosition(outputConsole.getDocument().getLength());
    }

    // --- PORTAL LAUNCHER: CHOOSE USER PORTAL OR BOOKING MANAGER PORTAL ---
    public static void showPortalLauncher(BookingService bookingService) {
        JDialog launcher = new JDialog((Frame) null, "EcoCAMPUS — Select Access Portal", true);
        launcher.setSize(480, 310);
        launcher.setLocationRelativeTo(null);
        launcher.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        launcher.setLayout(new BorderLayout(12, 12));

        JPanel banner = new JPanel(new GridLayout(2, 1, 0, 4));
        banner.setBackground(new Color(18, 32, 47));
        banner.setBorder(new EmptyBorder(16, 20, 16, 20));

        JLabel title = new JLabel("EcoCAMPUS — Smart Resource & Energy Optimizer");
        title.setForeground(Color.WHITE);
        title.setFont(new Font("SansSerif", Font.BOLD, 17));

        JLabel sub = new JLabel("Choose your portal to Sign In or Register an encrypted account");
        sub.setForeground(new Color(144, 202, 249));
        sub.setFont(new Font("SansSerif", Font.PLAIN, 12));

        banner.add(title);
        banner.add(sub);
        launcher.add(banner, BorderLayout.NORTH);

        JPanel cardsPanel = new JPanel(new GridLayout(1, 2, 14, 14));
        cardsPanel.setBorder(new EmptyBorder(16, 20, 20, 20));

        JButton userPortalBtn = new JButton("<html><center><b>Campus User Portal</b><br><br><small>For Students, Clubs & Faculty<br>coming to book venues</small></center></html>");
        userPortalBtn.setBackground(new Color(25, 118, 210));
        userPortalBtn.setForeground(Color.WHITE);
        userPortalBtn.setOpaque(true);
        userPortalBtn.setBorderPainted(false);
        userPortalBtn.setFont(new Font("SansSerif", Font.PLAIN, 13));

        JButton adminPortalBtn = new JButton("<html><center><b>Booking Manager Portal</b><br><br><small>For Admins to edit, approve<br>& oversee all bookings</small></center></html>");
        adminPortalBtn.setBackground(new Color(69, 39, 77));
        adminPortalBtn.setForeground(Color.WHITE);
        adminPortalBtn.setOpaque(true);
        adminPortalBtn.setBorderPainted(false);
        adminPortalBtn.setFont(new Font("SansSerif", Font.PLAIN, 13));

        userPortalBtn.addActionListener(e -> {
            launcher.dispose();
            showAuthDialog(bookingService, false);
        });

        adminPortalBtn.addActionListener(e -> {
            launcher.dispose();
            showAuthDialog(bookingService, true);
        });

        cardsPanel.add(userPortalBtn);
        cardsPanel.add(adminPortalBtn);
        launcher.add(cardsPanel, BorderLayout.CENTER);

        launcher.setVisible(true);
    }

    // --- DEDICATED LOGIN & SIGN UP DIALOG PER PORTAL ---
    public static void showAuthDialog(BookingService bookingService, boolean isAdminPortal) {
        String portalTitle = isAdminPortal ? "Booking Manager / Admin Portal" : "Campus User Booking Portal";
        JDialog authDialog = new JDialog((Frame) null, "EcoCAMPUS — " + portalTitle, true);
        authDialog.setSize(460, 420);
        authDialog.setLocationRelativeTo(null);
        authDialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        authDialog.setLayout(new BorderLayout(10, 10));

        JPanel topBanner = new JPanel(new GridLayout(2, 1));
        topBanner.setBackground(isAdminPortal ? new Color(55, 20, 40) : new Color(18, 32, 47));
        topBanner.setBorder(new EmptyBorder(14, 18, 14, 18));

        JLabel bannerTitle = new JLabel(portalTitle);
        bannerTitle.setForeground(Color.WHITE);
        bannerTitle.setFont(new Font("SansSerif", Font.BOLD, 18));

        JLabel bannerSub = new JLabel(isAdminPortal
                ? "Authorized Management Login & Admin Registration (SHA-256)"
                : "Organizer Sign In & New Account Registration (SHA-256)");
        bannerSub.setForeground(new Color(144, 202, 249));
        bannerSub.setFont(new Font("SansSerif", Font.PLAIN, 12));

        topBanner.add(bannerTitle);
        topBanner.add(bannerSub);
        authDialog.add(topBanner, BorderLayout.NORTH);

        JTabbedPane authTabs = new JTabbedPane();

        // ================= TAB 1: SIGN IN =================
        JPanel loginPanel = new JPanel(new GridBagLayout());
        loginPanel.setBorder(new EmptyBorder(12, 20, 12, 20));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 6, 6, 6);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        JTextField loginEmailField = new JTextField(isAdminPortal ? "admin@srmap.edu.in" : "gourisankar@srmap.edu.in");
        JPasswordField loginPassField = new JPasswordField(isAdminPortal ? "admin123" : "student123");
        JLabel loginStatus = new JLabel(" ");
        loginStatus.setForeground(new Color(198, 40, 40));

        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0.3;
        loginPanel.add(new JLabel("Email:"), gbc);
        gbc.gridx = 1; gbc.weightx = 0.7;
        loginPanel.add(loginEmailField, gbc);

        gbc.gridx = 0; gbc.gridy = 1;
        loginPanel.add(new JLabel("Password:"), gbc);
        gbc.gridx = 1;
        loginPanel.add(loginPassField, gbc);

        gbc.gridx = 0; gbc.gridy = 2; gbc.gridwidth = 2;
        loginPanel.add(loginStatus, gbc);

        JButton signInBtn = new JButton(isAdminPortal ? "Sign In as Booking Manager" : "Sign In to Book Venues");
        signInBtn.setBackground(isAdminPortal ? new Color(69, 39, 77) : new Color(25, 118, 210));
        signInBtn.setForeground(Color.WHITE);
        signInBtn.setOpaque(true);
        signInBtn.setBorderPainted(false);
        signInBtn.setFont(new Font("SansSerif", Font.BOLD, 13));

        signInBtn.addActionListener(e -> {
            UserSession session = bookingService.authenticateUser(loginEmailField.getText(), new String(loginPassField.getPassword()));
            if (session == null) {
                loginStatus.setText("❌ Invalid email or password.");
                return;
            }
            if (isAdminPortal && !session.isAdmin()) {
                loginStatus.setText("⛔ Access Denied: This account is not a Booking Manager/Admin.");
                return;
            }
            if (!isAdminPortal && session.isAdmin()) {
                loginStatus.setText("ℹ️ Admin accounts must sign in via the Booking Manager Portal.");
                return;
            }

            authDialog.dispose();
            new Main(bookingService, session).setVisible(true);
        });

        gbc.gridx = 0; gbc.gridy = 3; gbc.gridwidth = 2;
        gbc.insets = new Insets(12, 6, 6, 6);
        loginPanel.add(signInBtn, gbc);

        // ================= TAB 2: SIGN UP =================
        JPanel signUpPanel = new JPanel(new GridBagLayout());
        signUpPanel.setBorder(new EmptyBorder(10, 20, 10, 20));
        GridBagConstraints sgbc = new GridBagConstraints();
        sgbc.insets = new Insets(5, 6, 5, 6);
        sgbc.fill = GridBagConstraints.HORIZONTAL;

        JTextField regNameField = new JTextField();
        JComboBox<String> regRoleCombo = new JComboBox<>(isAdminPortal
                ? new String[]{"Admin"}
                : new String[]{"Student_Council", "Faculty", "Club_Lead"});
        JTextField regEmailField = new JTextField();
        JPasswordField regPassField = new JPasswordField();
        JTextField adminCodeField = new JTextField();
        JLabel regStatus = new JLabel(" ");
        regStatus.setForeground(new Color(198, 40, 40));

        int sRow = 0;
        sgbc.gridx = 0; sgbc.gridy = sRow; sgbc.weightx = 0.35;
        signUpPanel.add(new JLabel("Full Name:"), sgbc);
        sgbc.gridx = 1; sgbc.weightx = 0.65;
        signUpPanel.add(regNameField, sgbc);
        sRow++;

        sgbc.gridx = 0; sgbc.gridy = sRow;
        signUpPanel.add(new JLabel("Role:"), sgbc);
        sgbc.gridx = 1;
        signUpPanel.add(regRoleCombo, sgbc);
        sRow++;

        sgbc.gridx = 0; sgbc.gridy = sRow;
        signUpPanel.add(new JLabel("University Email:"), sgbc);
        sgbc.gridx = 1;
        signUpPanel.add(regEmailField, sgbc);
        sRow++;

        sgbc.gridx = 0; sgbc.gridy = sRow;
        signUpPanel.add(new JLabel("Password:"), sgbc);
        sgbc.gridx = 1;
        signUpPanel.add(regPassField, sgbc);
        sRow++;

        if (isAdminPortal) {
            sgbc.gridx = 0; sgbc.gridy = sRow;
            signUpPanel.add(new JLabel("Manager Auth Code:"), sgbc);
            sgbc.gridx = 1;
            signUpPanel.add(adminCodeField, sgbc);
            sRow++;
        }

        sgbc.gridx = 0; sgbc.gridy = sRow; sgbc.gridwidth = 2;
        signUpPanel.add(regStatus, sgbc);
        sRow++;

        JButton registerBtn = new JButton(isAdminPortal ? "Register Manager Account" : "Create User Account & Enter");
        registerBtn.setBackground(new Color(46, 125, 50));
        registerBtn.setForeground(Color.WHITE);
        registerBtn.setOpaque(true);
        registerBtn.setBorderPainted(false);
        registerBtn.setFont(new Font("SansSerif", Font.BOLD, 13));

        registerBtn.addActionListener(e -> {
            if (isAdminPortal && !ADMIN_INVITE_CODE.equals(adminCodeField.getText().trim())) {
                regStatus.setText("⛔ Invalid Manager Auth Code (Use: SRMAP-ADMIN).");
                return;
            }
            String fullName = regNameField.getText();
            String role = (String) regRoleCombo.getSelectedItem();
            String email = regEmailField.getText();
            String pass = new String(regPassField.getPassword());

            String result = bookingService.registerUser(fullName, role, email, pass);
            if ("SUCCESS".equals(result)) {
                UserSession newSession = bookingService.authenticateUser(email, pass);
                authDialog.dispose();
                new Main(bookingService, newSession).setVisible(true);
            } else {
                regStatus.setText(result);
            }
        });

        sgbc.gridx = 0; sgbc.gridy = sRow; sgbc.gridwidth = 2;
        signUpPanel.add(registerBtn, sgbc);

        authTabs.addTab("Sign In", loginPanel);
        authTabs.addTab("Sign Up", signUpPanel);
        authDialog.add(authTabs, BorderLayout.CENTER);

        JPanel bottomNav = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 6));
        JButton backBtn = new JButton("← Back to Portal Selection");
        backBtn.addActionListener(e -> {
            authDialog.dispose();
            showPortalLauncher(bookingService);
        });
        bottomNav.add(backBtn);
        authDialog.add(bottomNav, BorderLayout.SOUTH);

        authDialog.setVisible(true);
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            BookingService service = new BookingService();
            new Thread(service::syncExistingBookingsToMobile).start();
            showPortalLauncher(service);
        });
    }
}