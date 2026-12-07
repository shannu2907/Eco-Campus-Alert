package com.campus;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

public class BookingService {

    // =========================================================================
    // 1. AUTHENTICATION & SESSION MANAGEMENT (SHA-256 + RBAC)
    // =========================================================================

    public static class UserSession {
        public final int userId;
        public final String fullName;
        public final String role;
        public final String email;

        public UserSession(int userId, String fullName, String role, String email) {
            this.userId = userId;
            this.fullName = fullName;
            this.role = role;
            this.email = email;
        }

        public boolean isAdmin() {
            return "Admin".equalsIgnoreCase(this.role);
        }
    }

    public static String hashPassword(String plainPassword) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = md.digest(plainPassword.getBytes(StandardCharsets.UTF_8));
            StringBuilder hexString = new StringBuilder();
            for (byte b : hashBytes) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) hexString.append('0');
                hexString.append(hex);
            }
            return hexString.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 algorithm unavailable", e);
        }
    }

    public String registerUser(String fullName, String role, String email, String plainPassword) {
        if (fullName == null || fullName.trim().isEmpty() ||
            email == null || email.trim().isEmpty() ||
            plainPassword == null || plainPassword.length() < 4) {
            return "❌ All fields are required (Password must be at least 4 characters).";
        }

        String encryptedPassword = hashPassword(plainPassword);
        String sql = "INSERT INTO Users (full_name, role, email, password) VALUES (?, ?, ?, ?)";

        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, fullName.trim());
            stmt.setString(2, role);
            stmt.setString(3, email.trim().toLowerCase());
            stmt.setString(4, encryptedPassword);

            stmt.executeUpdate();
            return "SUCCESS";

        } catch (SQLException e) {
            if (e.getErrorCode() == 1062) {
                return "❌ An account with this email already exists. Please Sign In.";
            }
            return "❌ Registration failed: " + e.getMessage();
        }
    }

    public UserSession authenticateUser(String email, String plainPassword) {
        String encryptedPassword = hashPassword(plainPassword);
        String sql = "SELECT user_id, full_name, role, email FROM Users WHERE email = ? AND password = ?";

        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, email.trim().toLowerCase());
            stmt.setString(2, encryptedPassword);

            ResultSet rs = stmt.executeQuery();
            if (rs.next()) {
                return new UserSession(
                    rs.getInt("user_id"),
                    rs.getString("full_name"),
                    rs.getString("role"),
                    rs.getString("email")
                );
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return null;
    }

    // =========================================================================
    // 2. CORE BOOKING ENGINE (INTERVAL TREE + ACID + ENERGY + MOBILE ALERTS)
    // =========================================================================

    public void requestBooking(int userId, int venueId, LocalDateTime startTime, LocalDateTime endTime, String purpose) {
        if (!endTime.isAfter(startTime)) {
            String err = "End time (" + endTime + ") must be strictly after start time (" + startTime + ").";
            System.out.println("❌ " + err);
            MobileAlertObserver.sendErrorOrWarningAlert("Invalid Time Range", err);
            return;
        }

        String venueQuery = "SELECT venue_name, base_power_kw FROM Venues WHERE venue_id = ? AND is_active = TRUE";
        String userQuery = "SELECT full_name FROM Users WHERE user_id = ?";
        String insertBooking = "INSERT INTO Bookings (venue_id, user_id, start_time, end_time, purpose, booking_status) VALUES (?, ?, ?, ?, ?, 'Approved')";
        String insertEnergy = "INSERT INTO Energy_Logs (booking_id, venue_id, duration_hours, projected_energy_kwh) VALUES (?, ?, ?, ?)";

        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);

            try {
                // 1. Fetch venue & user details
                String venueName;
                double basePowerKw;
                try (PreparedStatement vStmt = conn.prepareStatement(venueQuery)) {
                    vStmt.setInt(1, venueId);
                    ResultSet vRs = vStmt.executeQuery();
                    if (!vRs.next()) {
                        conn.rollback();
                        String msg = "Venue ID #" + venueId + " does not exist or is inactive.";
                        System.out.println("❌ " + msg);
                        MobileAlertObserver.sendErrorOrWarningAlert("Invalid Venue", msg);
                        return;
                    }
                    venueName = vRs.getString("venue_name");
                    basePowerKw = vRs.getDouble("base_power_kw");
                }

                String userName = "Campus User";
                try (PreparedStatement uStmt = conn.prepareStatement(userQuery)) {
                    uStmt.setInt(1, userId);
                    ResultSet uRs = uStmt.executeQuery();
                    if (uRs.next()) {
                        userName = uRs.getString("full_name");
                    }
                }

                // 2. Load venue's active schedule into O(log N) IntervalTree and check overlap
                IntervalTree tree = loadVenueSchedule(conn, venueId);
                long startEpoch = startTime.toEpochSecond(ZoneOffset.UTC);
                long endEpoch = endTime.toEpochSecond(ZoneOffset.UTC);
                if (tree.isOverlapping(startEpoch, endEpoch)) {
                    conn.rollback();
                    System.out.println("⚠️ Conflict detected! Booking rejected for " + venueName);
                    MobileAlertObserver.sendErrorOrWarningAlert(
                        "Interval Tree Conflict",
                        "Rejected overlapping booking for " + venueName + " (ID #" + venueId + ")\n" +
                        "Requested by: " + userName + "\n" +
                        "Window: " + startTime + " to " + endTime
                    );
                    return;
                }

                // 3. Insert Booking & retrieve generated booking_id
                int bookingId = -1;
                try (PreparedStatement bStmt = conn.prepareStatement(insertBooking, Statement.RETURN_GENERATED_KEYS)) {
                    bStmt.setInt(1, venueId);
                    bStmt.setInt(2, userId);
                    bStmt.setTimestamp(3, Timestamp.valueOf(startTime));
                    bStmt.setTimestamp(4, Timestamp.valueOf(endTime));
                    bStmt.setString(5, purpose);
                    bStmt.executeUpdate();

                    ResultSet keys = bStmt.getGeneratedKeys();
                    if (keys.next()) {
                        bookingId = keys.getInt(1);
                    }
                }

                // 4. Calculate projected kWh & log into Energy_Logs atomically
                double durationHours = Duration.between(startTime, endTime).toMinutes() / 60.0;
                double projectedEnergyKwh = Math.round(basePowerKw * durationHours * 100.0) / 100.0;

                try (PreparedStatement eStmt = conn.prepareStatement(insertEnergy)) {
                    eStmt.setInt(1, bookingId);
                    eStmt.setInt(2, venueId);
                    eStmt.setDouble(3, durationHours);
                    eStmt.setDouble(4, projectedEnergyKwh);
                    eStmt.executeUpdate();
                }

                // 5. Commit ACID transaction
                conn.commit();
                System.out.println("✅ Booking #" + bookingId + " approved for " + venueName + " (" + projectedEnergyKwh + " kWh)");

                // 6. Dispatch booking & energy alert to Expo Go mobile monitor
                MobileAlertObserver.sendBookingAlert(
                    venueName,
                    userName,
                    startTime,
                    endTime,
                    durationHours,
                    projectedEnergyKwh,
                    purpose
                );

            } catch (SQLException ex) {
                conn.rollback();
                MobileAlertObserver.sendErrorOrWarningAlert("Database Transaction Rolled Back", ex.getMessage());
                throw ex;
            }
        } catch (SQLException e) {
            System.err.println("❌ Database error during booking: " + e.getMessage());
        }
    }

    // =========================================================================
    // 3. SMART AUTO-ALLOCATION & MANUAL CAPACITY GUARDRAILS
    // =========================================================================

    public String smartBookVenue(int userId, String eventCategory, int expectedAttendees,
                                 LocalDateTime startTime, LocalDateTime endTime, String purpose) {
        if (!endTime.isAfter(startTime)) {
            String err = "End time must be strictly after start time.";
            MobileAlertObserver.sendErrorOrWarningAlert("Invalid Time Range", err);
            return "❌ Error: " + err;
        }

        // Classify preferred venue_type from event category & attendee headcount
        String preferredType = null;
        String categoryLower = eventCategory.toLowerCase();

        if (categoryLower.contains("hackathon") || categoryLower.contains("coding") || categoryLower.contains("lab")) {
            preferredType = (expectedAttendees > 60) ? "Auditorium" : "Lab";
        } else if (categoryLower.contains("summit") || categoryLower.contains("fest") || categoryLower.contains("conference")) {
            preferredType = (expectedAttendees > 120) ? "Auditorium" : "Seminar_Hall";
        } else if (categoryLower.contains("seminar") || categoryLower.contains("workshop") || categoryLower.contains("talk")) {
            preferredType = (expectedAttendees > 120) ? "Auditorium" : "Seminar_Hall";
        }

        String sql = "SELECT venue_id, venue_name, venue_type, capacity, base_power_kw " +
                     "FROM Venues WHERE is_active = TRUE AND capacity >= ? " +
                     "ORDER BY " +
                     "  CASE WHEN venue_type = ? THEN 0 ELSE 1 END ASC, " +
                     "  capacity ASC, " +
                     "  base_power_kw ASC";

        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, expectedAttendees);
            stmt.setString(2, preferredType != null ? preferredType : "");

            ResultSet rs = stmt.executeQuery();
            List<Integer> candidateIds = new ArrayList<>();
            List<String> candidateDetails = new ArrayList<>();

            while (rs.next()) {
                candidateIds.add(rs.getInt("venue_id"));
                candidateDetails.add(rs.getString("venue_name") + " [" + rs.getString("venue_type") +
                                     " | Cap: " + rs.getInt("capacity") +
                                     " | " + rs.getDouble("base_power_kw") + " kW]");
            }

            if (candidateIds.isEmpty()) {
                String msg = "No active campus venue can accommodate " + expectedAttendees + " attendees.";
                MobileAlertObserver.sendErrorOrWarningAlert("Capacity Exceeded", msg);
                return "❌ " + msg;
            }

            // Test candidates in priority order against IntervalTree
            for (int i = 0; i < candidateIds.size(); i++) {
                int vId = candidateIds.get(i);
                IntervalTree tree = loadVenueSchedule(conn, vId);

                long startEpoch = startTime.toEpochSecond(ZoneOffset.UTC);
                long endEpoch = endTime.toEpochSecond(ZoneOffset.UTC);
                if (!tree.isOverlapping(startEpoch, endEpoch)) {
                    String fullPurpose = "[" + eventCategory + " | " + expectedAttendees + " ppl] " + purpose;
                    requestBooking(userId, vId, startTime, endTime, fullPurpose);

                    return "✅ SMART ALLOCATION SUCCESSFUL!\n" +
                           "• Assigned Venue: " + candidateDetails.get(i) + "\n" +
                           "• Selection Logic: Matched '" + eventCategory + "' (" + expectedAttendees + " attendees) with lowest energy footprint & zero schedule overlap.";
                }
            }

            String conflictMsg = "All suitable venues for " + expectedAttendees + " attendees are already booked between " + startTime + " and " + endTime + ".";
            MobileAlertObserver.sendErrorOrWarningAlert("Smart Allocation Conflict", conflictMsg);
            return "⚠️ Scheduling Conflict: " + conflictMsg;

        } catch (SQLException e) {
            MobileAlertObserver.sendErrorOrWarningAlert("Smart Allocation DB Error", e.getMessage());
            return "❌ Database Error during smart allocation: " + e.getMessage();
        }
    }

    public String checkManualVenueCapacity(int venueId, int expectedAttendees) {
        String sql = "SELECT venue_name, capacity, base_power_kw FROM Venues WHERE venue_id = ? AND is_active = TRUE";
        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, venueId);
            ResultSet rs = stmt.executeQuery();

            if (!rs.next()) {
                return "NOT_FOUND";
            }

            String venueName = rs.getString("venue_name");
            int capacity = rs.getInt("capacity");
            double powerKw = rs.getDouble("base_power_kw");

            if (expectedAttendees > capacity) {
                return "UNDER:" + venueName + " only holds " + capacity + " people, which is less than your " +
                       expectedAttendees + " attendees (" + (expectedAttendees - capacity) + " seats short).";
            }

            if (capacity >= expectedAttendees * 2.5 && (capacity - expectedAttendees) >= 50) {
                return "OVER:" + venueName + " has a capacity of " + capacity + " people (" + powerKw + " kW), " +
                       "which is significantly larger than your " + expectedAttendees + " attendees.\n\n" +
                       "Running HVAC & lighting for an oversized venue causes unnecessary energy waste.\n" +
                       "Do you still want to book this venue anyway?";
            }

            return "OK";
        } catch (SQLException e) {
            return "ERROR:" + e.getMessage();
        }
    }

    // =========================================================================
    // 4. BOOKING CANCELLATION & ADMIN EDIT / RESCHEDULE
    // =========================================================================

    public String cancelBooking(int bookingId) {
        String checkSql = "SELECT b.booking_id, v.venue_name, b.start_time, b.end_time, b.booking_status " +
                          "FROM Bookings b JOIN Venues v ON b.venue_id = v.venue_id " +
                          "WHERE b.booking_id = ?";
        String deleteEnergySql = "DELETE FROM Energy_Logs WHERE booking_id = ?";
        String updateBookingSql = "UPDATE Bookings SET booking_status = 'Cancelled' WHERE booking_id = ?";

        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);

            try (PreparedStatement checkStmt = conn.prepareStatement(checkSql)) {
                checkStmt.setInt(1, bookingId);
                ResultSet rs = checkStmt.executeQuery();

                if (!rs.next()) {
                    conn.rollback();
                    return "❌ Booking ID #" + bookingId + " does not exist.";
                }

                String currentStatus = rs.getString("booking_status");
                String venueName = rs.getString("venue_name");
                String timeWindow = rs.getTimestamp("start_time").toLocalDateTime() + " to " +
                                    rs.getTimestamp("end_time").toLocalDateTime();

                if ("Cancelled".equalsIgnoreCase(currentStatus)) {
                    conn.rollback();
                    return "⚠️ Booking ID #" + bookingId + " is already cancelled.";
                }

                try (PreparedStatement energyStmt = conn.prepareStatement(deleteEnergySql)) {
                    energyStmt.setInt(1, bookingId);
                    energyStmt.executeUpdate();
                }

                try (PreparedStatement cancelStmt = conn.prepareStatement(updateBookingSql)) {
                    cancelStmt.setInt(1, bookingId);
                    cancelStmt.executeUpdate();
                }

                conn.commit();

                MobileAlertObserver.sendErrorOrWarningAlert(
                    "Booking Cancelled (#" + bookingId + ")",
                    "Venue: " + venueName + "\nFreed Slot: " + timeWindow + "\nProjected energy log reversed."
                );

                return "🗑️ CANCELLED Booking #" + bookingId + " (" + venueName + " | " + timeWindow + ").\n" +
                       "• Slot freed in Interval Tree & projected energy log reversed.";

            } catch (SQLException ex) {
                conn.rollback();
                throw ex;
            }
        } catch (SQLException e) {
            return "❌ Database Error during cancellation: " + e.getMessage();
        }
    }

    public String updateBookingAsAdmin(int bookingId, int newVenueId, LocalDateTime newStart,
                                       LocalDateTime newEnd, String newPurpose, String newStatus) {
        if (!newEnd.isAfter(newStart)) {
            return "❌ Error: End time must be strictly after start time.";
        }

        String conflictQuery = "SELECT start_time, end_time FROM Bookings " +
                               "WHERE venue_id = ? AND booking_id <> ? AND booking_status IN ('Approved', 'Pending')";
        String venuePowerQuery = "SELECT venue_name, base_power_kw FROM Venues WHERE venue_id = ? AND is_active = TRUE";
        String updateBookingSql = "UPDATE Bookings SET venue_id = ?, start_time = ?, end_time = ?, purpose = ?, booking_status = ? WHERE booking_id = ?";
        String deleteEnergySql = "DELETE FROM Energy_Logs WHERE booking_id = ?";
        String insertEnergySql = "INSERT INTO Energy_Logs (booking_id, venue_id, duration_hours, projected_energy_kwh) VALUES (?, ?, ?, ?)";

        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);

            try {
                String venueName;
                double basePowerKw;
                try (PreparedStatement vStmt = conn.prepareStatement(venuePowerQuery)) {
                    vStmt.setInt(1, newVenueId);
                    ResultSet vRs = vStmt.executeQuery();
                    if (!vRs.next()) {
                        conn.rollback();
                        return "❌ Venue ID #" + newVenueId + " does not exist or is inactive.";
                    }
                    venueName = vRs.getString("venue_name");
                    basePowerKw = vRs.getDouble("base_power_kw");
                }

                if (!"Cancelled".equalsIgnoreCase(newStatus) && !"Rejected".equalsIgnoreCase(newStatus)) {
                    IntervalTree tree = new IntervalTree();
                    try (PreparedStatement cStmt = conn.prepareStatement(conflictQuery)) {
                        cStmt.setInt(1, newVenueId);
                        cStmt.setInt(2, bookingId);
                        ResultSet cRs = cStmt.executeQuery();
                        while (cRs.next()) {
                            long existingStart = cRs.getTimestamp("start_time").toLocalDateTime().toEpochSecond(ZoneOffset.UTC);
                            long existingEnd = cRs.getTimestamp("end_time").toLocalDateTime().toEpochSecond(ZoneOffset.UTC);
                            tree.insert(
                                existingStart,
                                existingEnd
                            );
                        }
                    }

                    long newStartEpoch = newStart.toEpochSecond(ZoneOffset.UTC);
                    long newEndEpoch = newEnd.toEpochSecond(ZoneOffset.UTC);
                    if (tree.isOverlapping(newStartEpoch, newEndEpoch)) {
                        conn.rollback();
                        String conflictMsg = venueName + " is already booked during " + newStart + " to " + newEnd + ".";
                        MobileAlertObserver.sendErrorOrWarningAlert("Admin Edit Conflict", conflictMsg);
                        return "⚠️ Interval Tree Conflict: " + conflictMsg;
                    }
                }

                try (PreparedStatement uStmt = conn.prepareStatement(updateBookingSql)) {
                    uStmt.setInt(1, newVenueId);
                    uStmt.setTimestamp(2, Timestamp.valueOf(newStart));
                    uStmt.setTimestamp(3, Timestamp.valueOf(newEnd));
                    uStmt.setString(4, newPurpose);
                    uStmt.setString(5, newStatus);
                    uStmt.setInt(6, bookingId);
                    if (uStmt.executeUpdate() == 0) {
                        conn.rollback();
                        return "❌ Booking ID #" + bookingId + " not found.";
                    }
                }

                try (PreparedStatement delE = conn.prepareStatement(deleteEnergySql)) {
                    delE.setInt(1, bookingId);
                    delE.executeUpdate();
                }

                double hours = Duration.between(newStart, newEnd).toMinutes() / 60.0;
                double kwh = Math.round(basePowerKw * hours * 100.0) / 100.0;

                if ("Approved".equalsIgnoreCase(newStatus) || "Pending".equalsIgnoreCase(newStatus)) {
                    try (PreparedStatement insE = conn.prepareStatement(insertEnergySql)) {
                        insE.setInt(1, bookingId);
                        insE.setInt(2, newVenueId);
                        insE.setDouble(3, hours);
                        insE.setDouble(4, kwh);
                        insE.executeUpdate();
                    }
                }

                conn.commit();

                MobileAlertObserver.sendBookingAlert(
                    venueName + " (Admin Modified #" + bookingId + ")",
                    "Booking Manager",
                    newStart,
                    newEnd,
                    hours,
                    ("Approved".equalsIgnoreCase(newStatus) || "Pending".equalsIgnoreCase(newStatus)) ? kwh : 0.0,
                    "[" + newStatus + "] " + newPurpose
                );

                return "✅ ADMIN UPDATE SAVED for Booking #" + bookingId + " -> " + venueName +
                       " [" + newStatus + "] (" + newStart + " to " + newEnd + ").";

            } catch (SQLException ex) {
                conn.rollback();
                throw ex;
            }
        } catch (SQLException e) {
            return "❌ Database Error updating booking: " + e.getMessage();
        }
    }

    // =========================================================================
    // 5. INTERVAL TREE LOADER & GUI DATA QUERIES
    // =========================================================================

    private IntervalTree loadVenueSchedule(Connection conn, int venueId) throws SQLException {
        IntervalTree tree = new IntervalTree();
        String query = "SELECT start_time, end_time FROM Bookings " +
                       "WHERE venue_id = ? AND booking_status IN ('Approved', 'Pending')";
        try (PreparedStatement stmt = conn.prepareStatement(query)) {
            stmt.setInt(1, venueId);
            ResultSet rs = stmt.executeQuery();
            while (rs.next()) {
                long existingStart = rs.getTimestamp("start_time").toLocalDateTime().toEpochSecond(ZoneOffset.UTC);
                long existingEnd = rs.getTimestamp("end_time").toLocalDateTime().toEpochSecond(ZoneOffset.UTC);
                tree.insert(
                    existingStart,
                    existingEnd
                );
            }
        }
        return tree;
    }

    public List<String[]> getAllVenuesForGUI() {
        List<String[]> rows = new ArrayList<>();
        String sql = "SELECT venue_id, venue_name, venue_type, building_name, capacity, base_power_kw FROM Venues WHERE is_active = TRUE";
        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                rows.add(new String[]{
                    String.valueOf(rs.getInt("venue_id")),
                    rs.getString("venue_name"),
                    rs.getString("venue_type"),
                    rs.getString("building_name"),
                    String.valueOf(rs.getInt("capacity")),
                    rs.getDouble("base_power_kw") + " kW"
                });
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return rows;
    }

    public List<String[]> getBookingsForRole(UserSession session) {
        List<String[]> rows = new ArrayList<>();
        String sql = session.isAdmin()
            ? "SELECT b.booking_id, u.full_name, v.venue_name, b.start_time, b.end_time, b.purpose, b.booking_status " +
              "FROM Bookings b " +
              "JOIN Venues v ON b.venue_id = v.venue_id " +
              "JOIN Users u ON b.user_id = u.user_id " +
              "WHERE b.booking_status IN ('Approved', 'Pending') ORDER BY b.start_time ASC"
            : "SELECT b.booking_id, u.full_name, v.venue_name, b.start_time, b.end_time, b.purpose, b.booking_status " +
              "FROM Bookings b " +
              "JOIN Venues v ON b.venue_id = v.venue_id " +
              "JOIN Users u ON b.user_id = u.user_id " +
              "WHERE b.user_id = ? AND b.booking_status IN ('Approved', 'Pending') ORDER BY b.start_time ASC";

        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            if (!session.isAdmin()) {
                stmt.setInt(1, session.userId);
            }

            ResultSet rs = stmt.executeQuery();
            while (rs.next()) {
                rows.add(new String[]{
                    String.valueOf(rs.getInt("booking_id")),
                    rs.getString("full_name"),
                    rs.getString("venue_name"),
                    rs.getTimestamp("start_time").toLocalDateTime().toString().replace("T", " "),
                    rs.getTimestamp("end_time").toLocalDateTime().toString().replace("T", " "),
                    rs.getString("purpose"),
                    rs.getString("booking_status")
                });
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return rows;
    }

    public double getTotalProjectedEnergyKwh() {
        String sql = "SELECT COALESCE(SUM(projected_energy_kwh), 0) AS total_kwh FROM Energy_Logs";
        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            if (rs.next()) {
                return rs.getDouble("total_kwh");
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return 0.0;
    }
    // Pushes existing Approved/Pending bookings from MySQL to the Expo mobile monitor on startup
    public void syncExistingBookingsToMobile() {
        String sql = "SELECT b.booking_id, u.full_name, v.venue_name, b.start_time, b.end_time, b.purpose, " +
                     "COALESCE(e.duration_hours, 0) AS duration_hours, COALESCE(e.projected_energy_kwh, 0) AS kwh " +
                     "FROM Bookings b " +
                     "JOIN Venues v ON b.venue_id = v.venue_id " +
                     "JOIN Users u ON b.user_id = u.user_id " +
                     "LEFT JOIN Energy_Logs e ON b.booking_id = e.booking_id " +
                     "WHERE b.booking_status IN ('Approved', 'Pending') " +
                     "ORDER BY b.start_time ASC";

        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                MobileAlertObserver.sendBookingAlert(
                    rs.getString("venue_name") + " [Existing #" + rs.getInt("booking_id") + "]",
                    rs.getString("full_name"),
                    rs.getTimestamp("start_time").toLocalDateTime(),
                    rs.getTimestamp("end_time").toLocalDateTime(),
                    rs.getDouble("duration_hours"),
                    rs.getDouble("kwh"),
                    rs.getString("purpose")
                );
                try { Thread.sleep(120); } catch (InterruptedException ignored) {}
            }
        } catch (SQLException e) {
            System.err.println("⚠️ Could not sync existing bookings to mobile: " + e.getMessage());
        }
    }
}