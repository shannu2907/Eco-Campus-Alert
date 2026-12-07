package com.campus;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

public class EnergyObserver {
    
    public void onBookingSuccess(Connection conn, int bookingId, int venueId, double durationHours, double basePowerKw) throws SQLException {
        String sql = "INSERT INTO Energy_Logs (booking_id, venue_id, duration_hours, projected_energy_kwh) VALUES (?, ?, ?, ?)";
        
        double projectedEnergy = durationHours * basePowerKw;
        
        try (PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setInt(1, bookingId);
            pstmt.setInt(2, venueId);
            pstmt.setDouble(3, durationHours);
            pstmt.setDouble(4, projectedEnergy);
            pstmt.executeUpdate();
            
            System.out.println("⚡ Energy Logged: " + projectedEnergy + " kWh projected for Booking ID: " + bookingId);
        }
    }

}