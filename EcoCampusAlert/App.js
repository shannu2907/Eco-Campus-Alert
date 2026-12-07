import React, { useState, useEffect, useRef } from 'react';
import {
  StyleSheet,
  Text,
  View,
  FlatList,
  Vibration,
  Alert,
  TouchableOpacity,
  TextInput,
  SafeAreaView,
  StatusBar,
} from 'react-native';
import Constants from 'expo-constants';
import { createAudioPlayer, setAudioModeAsync } from 'expo-audio';

function detectMacIp() {
  const hostUri =
    Constants.expoConfig?.hostUri ||
    Constants.expoGoConfig?.debuggerHost ||
    Constants.manifest2?.extra?.expoGo?.debuggerHost ||
    '';
  return hostUri ? hostUri.split(':')[0] : '10.7.212.48';
}

function buildChimeDataUri(isCritical) {
  const sampleRate = 22050;
  const durationSec = isCritical ? 0.45 : 0.25;
  const numSamples = Math.floor(sampleRate * durationSec);
  const bytesPerSample = 2;
  const dataSize = numSamples * bytesPerSample;
  const buffer = new ArrayBuffer(44 + dataSize);
  const view = new DataView(buffer);

  const writeStr = (offset, str) => {
    for (let i = 0; i < str.length; i++) view.setUint8(offset + i, str.charCodeAt(i));
  };

  writeStr(0, 'RIFF');
  view.setUint32(4, 36 + dataSize, true);
  writeStr(8, 'WAVE');
  writeStr(12, 'fmt ');
  view.setUint32(16, 16, true);
  view.setUint16(20, 1, true);
  view.setUint16(22, 1, true);
  view.setUint32(24, sampleRate, true);
  view.setUint32(28, sampleRate * bytesPerSample, true);
  view.setUint16(32, bytesPerSample, true);
  view.setUint16(34, 16, true);
  writeStr(36, 'data');
  view.setUint32(40, dataSize, true);

  for (let i = 0; i < numSamples; i++) {
    const t = i / sampleRate;
    const freq = isCritical
      ? (t < 0.2 ? 980 : 1240)
      : (t < 0.12 ? 660 : 880);
    const envelope = Math.max(0, 1 - t / durationSec);
    const sample = Math.sin(2 * Math.PI * freq * t) * envelope * 0.7;
    view.setInt16(44 + i * 2, sample * 32767, true);
  }

  const bytes = new Uint8Array(buffer);
  const chars = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';
  let base64 = '';
  for (let i = 0; i < bytes.length; i += 3) {
    const b1 = bytes[i];
    const b2 = i + 1 < bytes.length ? bytes[i + 1] : 0;
    const b3 = i + 2 < bytes.length ? bytes[i + 2] : 0;
    base64 += chars[b1 >> 2];
    base64 += chars[((b1 & 3) << 4) | (b2 >> 4)];
    base64 += i + 1 < bytes.length ? chars[((b2 & 15) << 2) | (b3 >> 6)] : '=';
    base64 += i + 2 < bytes.length ? chars[b3 & 63] : '=';
  }
  return 'data:audio/wav;base64,' + base64;
}

async function playAlertSound(isCritical) {
  try {
    await setAudioModeAsync({ playsInSilentMode: true });
    const player = createAudioPlayer({ uri: buildChimeDataUri(isCritical) });
    player.play();
    setTimeout(() => {
      try { player.remove(); } catch (_) {}
    }, 1000);
  } catch (e) {
    console.log('Audio playback skipped:', e);
  }
}

export default function App() {
  const [macIp, setMacIp] = useState(detectMacIp());
  const [alerts, setAlerts] = useState([]);
  const [connected, setConnected] = useState(false);
  const [filter, setFilter] = useState('ALL');
  const [showIpEdit, setShowIpEdit] = useState(false);
  const seenIds = useRef(new Set());

  const bridgeUrl = `http://${macIp.trim()}:4000/alerts`;

  useEffect(() => {
    const fetchAlerts = async () => {
      try {
        const res = await fetch(bridgeUrl);
        if (!res.ok) throw new Error('Bridge error');
        const data = await res.json();
        setConnected(true);

        for (const item of data) {
          if (!seenIds.current.has(item.id)) {
            seenIds.current.add(item.id);
            const isCritical = item.type === 'ERROR' || item.highEnergy;
            playAlertSound(isCritical);
            Vibration.vibrate(isCritical ? [0, 350, 150, 350] : 250);
            Alert.alert(item.title, item.body);
          }
        }
        setAlerts(data);
      } catch (err) {
        setConnected(false);
      }
    };

    fetchAlerts();
    const interval = setInterval(fetchAlerts, 1500);
    return () => clearInterval(interval);
  }, [bridgeUrl]);

  const sendTestPing = async () => {
    try {
      await fetch(`http://${macIp.trim()}:4000/alert`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          type: 'BOOKING',
          title: '✅ Connection & Audio Verified!',
          body: 'Your phone is linked to EcoCAMPUS on Mac (' + macIp + ') with live audio chimes.',
          highEnergy: false,
        }),
      });
    } catch (e) {
      Alert.alert(
        'Bridge Offline',
        `Could not reach http://${macIp}:4000.\n\nMake sure "node alert-bridge.js" is running in your Mac terminal.`
      );
    }
  };

  const filteredAlerts = alerts.filter((item) => {
    if (filter === 'ALL') return true;
    if (filter === 'HIGH_ENERGY') return item.highEnergy || item.type === 'HIGH_ENERGY';
    return item.type === filter;
  });

  const bookingCount = alerts.filter((a) => a.type === 'BOOKING' || a.type === 'HIGH_ENERGY').length;
  const highEnergyCount = alerts.filter((a) => a.highEnergy || a.type === 'HIGH_ENERGY').length;
  const errorCount = alerts.filter((a) => a.type === 'ERROR').length;

  const getCardTheme = (item) => {
    if (item.type === 'ERROR') {
      return {
        border: '#EF4444',
        bg: '#2A161A',
        badgeBg: '#DC2626',
        badgeText: '🚨 CONFLICT / CAPACITY ERROR',
      };
    }
    if (item.highEnergy || item.type === 'HIGH_ENERGY') {
      return {
        border: '#F59E0B',
        bg: '#292013',
        badgeBg: '#D97706',
        badgeText: '⚡ HIGH ENERGY LOAD (>50 kWh)',
      };
    }
    return {
      border: '#10B981',
      bg: '#16242F',
      badgeBg: '#059669',
      badgeText: '✅ VENUE BOOKED',
    };
  };

  return (
    <SafeAreaView style={styles.container}>
      <StatusBar barStyle="light-content" backgroundColor="#0B1120" />

      <View style={styles.header}>
        <View>
          <Text style={styles.brandTag}>SRM UNIVERSITY-AP • SMART CAMPUS</Text>
          <Text style={styles.headerTitle}>EcoCAMPUS Monitor</Text>
        </View>
        <TouchableOpacity
          style={[styles.statusPill, connected ? styles.pillOnline : styles.pillOffline]}
          onPress={() => setShowIpEdit(!showIpEdit)}
        >
          <View style={[styles.dot, { backgroundColor: connected ? '#10B981' : '#EF4444' }]} />
          <Text style={styles.statusText}>{connected ? 'LIVE' : 'OFFLINE'}</Text>
        </TouchableOpacity>
      </View>

      <View style={styles.ipBar}>
        <Text style={styles.ipLabel}>Mac Bridge: {macIp}:4000</Text>
        <View style={styles.ipActions}>
          <TouchableOpacity onPress={() => setShowIpEdit(!showIpEdit)} style={styles.smallBtn}>
            <Text style={styles.smallBtnText}>{showIpEdit ? 'Done' : 'Edit IP'}</Text>
          </TouchableOpacity>
          <TouchableOpacity onPress={sendTestPing} style={[styles.smallBtn, { backgroundColor: '#2563EB' }]}>
            <Text style={styles.smallBtnText}>Test Alert</Text>
          </TouchableOpacity>
        </View>
      </View>

      {showIpEdit && (
        <View style={styles.ipInputRow}>
          <TextInput
            style={styles.ipInput}
            value={macIp}
            onChangeText={setMacIp}
            placeholder="Enter Mac Wi-Fi IP (e.g., 10.7.212.48)"
            placeholderTextColor="#64748B"
            keyboardType="numeric"
          />
        </View>
      )}

      <View style={styles.statsRow}>
        <View style={styles.statCard}>
          <Text style={[styles.statNumber, { color: '#38BDF8' }]}>{bookingCount}</Text>
          <Text style={styles.statLabel}>Bookings</Text>
        </View>
        <View style={styles.statCard}>
          <Text style={[styles.statNumber, { color: '#FBBF24' }]}>{highEnergyCount}</Text>
          <Text style={styles.statLabel}>High kWh</Text>
        </View>
        <View style={styles.statCard}>
          <Text style={[styles.statNumber, { color: '#F87171' }]}>{errorCount}</Text>
          <Text style={styles.statLabel}>Errors</Text>
        </View>
      </View>

      <View style={styles.filterRow}>
        {[
          { key: 'ALL', label: `All (${alerts.length})` },
          { key: 'BOOKING', label: 'Bookings' },
          { key: 'HIGH_ENERGY', label: '⚡ Energy' },
          { key: 'ERROR', label: '🚨 Errors' },
        ].map((tab) => (
          <TouchableOpacity
            key={tab.key}
            style={[styles.filterPill, filter === tab.key && styles.filterPillActive]}
            onPress={() => setFilter(tab.key)}
          >
            <Text style={[styles.filterText, filter === tab.key && styles.filterTextActive]}>
              {tab.label}
            </Text>
          </TouchableOpacity>
        ))}
      </View>

      <FlatList
        data={filteredAlerts}
        keyExtractor={(item) => item.id}
        contentContainerStyle={{ paddingBottom: 24 }}
        ListEmptyComponent={
          <View style={styles.emptyBox}>
            <Text style={styles.emptyIcon}>📡</Text>
            <Text style={styles.emptyTitle}>
              {connected ? 'Listening for Java Events...' : 'Waiting for Mac Bridge'}
            </Text>
            <Text style={styles.emptySub}>
              {connected
                ? 'Book a venue, trigger an Interval Tree conflict, or test capacity limits in EcoCAMPUS to receive instant alerts with audio.'
                : `Run "node alert-bridge.js" in your Mac terminal, or tap "Edit IP" above if your Mac IP differs from ${macIp}.`}
            </Text>
          </View>
        }
        renderItem={({ item }) => {
          const theme = getCardTheme(item);
          return (
            <View style={[styles.card, { backgroundColor: theme.bg, borderLeftColor: theme.border }]}>
              <View style={styles.cardHeader}>
                <View style={[styles.badge, { backgroundColor: theme.badgeBg }]}>
                  <Text style={styles.badgeText}>{theme.badgeText}</Text>
                </View>
                <Text style={styles.cardTime}>{item.time}</Text>
              </View>
              <Text style={styles.cardTitle}>{item.title}</Text>
              <Text style={styles.cardBody}>{item.body}</Text>
            </View>
          );
        }}
      />
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  container: { flex: 1, backgroundColor: '#0B1120', paddingHorizontal: 16, paddingTop: 12 },
  header: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', marginBottom: 12 },
  brandTag: { color: '#38BDF8', fontSize: 10, fontWeight: '700', letterSpacing: 1 },
  headerTitle: { color: '#F8FAFC', fontSize: 24, fontWeight: '800', marginTop: 2 },
  statusPill: { flexDirection: 'row', alignItems: 'center', paddingHorizontal: 10, paddingVertical: 5, borderRadius: 20 },
  pillOnline: { backgroundColor: 'rgba(16, 185, 129, 0.15)', borderWidth: 1, borderColor: '#10B981' },
  pillOffline: { backgroundColor: 'rgba(239, 68, 68, 0.15)', borderWidth: 1, borderColor: '#EF4444' },
  dot: { width: 8, height: 8, borderRadius: 4, marginRight: 6 },
  statusText: { color: '#F8FAFC', fontSize: 11, fontWeight: '700' },

  ipBar: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'center',
    backgroundColor: '#131C31',
    paddingHorizontal: 12,
    paddingVertical: 8,
    borderRadius: 10,
    marginBottom: 12,
  },
  ipLabel: { color: '#94A3B8', fontSize: 12, fontFamily: 'monospace' },
  ipActions: { flexDirection: 'row', gap: 8 },
  smallBtn: { backgroundColor: '#334155', paddingHorizontal: 10, paddingVertical: 5, borderRadius: 6 },
  smallBtnText: { color: '#FFFFFF', fontSize: 11, fontWeight: '600' },
  ipInputRow: { marginBottom: 12 },
  ipInput: {
    backgroundColor: '#1E293B',
    color: '#FFFFFF',
    paddingHorizontal: 12,
    paddingVertical: 8,
    borderRadius: 8,
    borderWidth: 1,
    borderColor: '#38BDF8',
    fontFamily: 'monospace',
  },

  statsRow: { flexDirection: 'row', gap: 10, marginBottom: 14 },
  statCard: {
    flex: 1,
    backgroundColor: '#131C31',
    paddingVertical: 12,
    borderRadius: 12,
    alignItems: 'center',
    borderWidth: 1,
    borderColor: '#1E293B',
  },
  statNumber: { fontSize: 22, fontWeight: '800' },
  statLabel: { color: '#94A3B8', fontSize: 11, marginTop: 2, fontWeight: '600' },

  filterRow: { flexDirection: 'row', gap: 8, marginBottom: 14 },
  filterPill: {
    paddingHorizontal: 12,
    paddingVertical: 6,
    borderRadius: 20,
    backgroundColor: '#131C31',
    borderWidth: 1,
    borderColor: '#1E293B',
  },
  filterPillActive: { backgroundColor: '#2563EB', borderColor: '#3B82F6' },
  filterText: { color: '#94A3B8', fontSize: 12, fontWeight: '600' },
  filterTextActive: { color: '#FFFFFF' },

  emptyBox: { alignItems: 'center', marginTop: 48, paddingHorizontal: 24 },
  emptyIcon: { fontSize: 36, marginBottom: 10 },
  emptyTitle: { color: '#E2E8F0', fontSize: 16, fontWeight: '700', marginBottom: 6 },
  emptySub: { color: '#64748B', fontSize: 13, textAlign: 'center', lineHeight: 19 },

  card: {
    padding: 15,
    borderRadius: 14,
    marginBottom: 12,
    borderLeftWidth: 5,
    shadowColor: '#000',
    shadowOpacity: 0.25,
    shadowRadius: 6,
    elevation: 3,
  },
  cardHeader: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', marginBottom: 8 },
  badge: { paddingHorizontal: 8, paddingVertical: 3, borderRadius: 5 },
  badgeText: { color: '#FFFFFF', fontSize: 10, fontWeight: '800' },
  cardTime: { color: '#94A3B8', fontSize: 11 },
  cardTitle: { color: '#FFFFFF', fontSize: 16, fontWeight: '700', marginBottom: 6 },
  cardBody: { color: '#CBD5E1', fontSize: 13, lineHeight: 19 },
});