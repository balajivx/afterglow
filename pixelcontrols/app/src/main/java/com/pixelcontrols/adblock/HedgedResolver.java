package com.pixelcontrols.adblock;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolver tuned for weak, lossy links. Pure Java (desktop-testable).
 *
 * Asks the first server; if it hasn't answered after {@link #hedgeMs}, the same query also goes
 * to the next server (and so on). After {@link #retransmitMs} every server asked so far gets the
 * query again, covering packets lost on the way. The first valid answer wins. A SERVFAIL is kept
 * only as a last resort while other servers may still answer.
 *
 * Adaptive (2026-11-24, "no delays, no drops"): it learns each server's usual reply time. Servers are asked
 * fastest first (the network's own DNS, first in the list, gets a {@link #HOME_BONUS_MS} head start: ISP DNS points
 * at the video caches inside the ISP), and the next server is asked once the first is 3x late (at least
 * {@link #MIN_HEDGE_MS}) instead of a fixed 600 ms. A server that didn't answer is moved to the back for 5 minutes.
 * {@link #reset()} forgets everything (network changed).
 */
public final class HedgedResolver {

    /** Creates the UDP socket (on Android: protected from the VPN and bound to the real network). */
    public interface SocketFactory {
        DatagramSocket create() throws IOException;
    }

    final SocketFactory factory;
    public int hedgeMs = 600, retransmitMs = 1500, deadlineMs = 4500;

    public HedgedResolver(SocketFactory factory) { this.factory = factory; }

    static final int MIN_HEDGE_MS = 100, HOME_BONUS_MS = 20;
    static final long PENALTY_MS = 5 * 60_000;
    public boolean adaptive = true;

    private static final class Stat { volatile double rtt = -1; volatile long badUntil; }
    private final ConcurrentHashMap<InetSocketAddress, Stat> stats = new ConcurrentHashMap<>();

    /** Forget what was learnt (the phone moved to another network). */
    public void reset() { stats.clear(); }

    /** Learnt reply time of a server in ms, or -1 if unknown (tests and diagnostics). */
    public long rttOf(InetSocketAddress a) { Stat st = stats.get(a); return st == null || st.rtt < 0 ? -1 : Math.round(st.rtt); }

    /** Servers in the order to ask: fastest known first, silent ones last, unknown ones in their given place. */
    public List<InetSocketAddress> order(List<InetSocketAddress> servers) {
        if (!adaptive) return servers;
        final long now = System.currentTimeMillis();
        List<InetSocketAddress> out = new ArrayList<>(servers);
        final List<InetSocketAddress> given = servers;
        out.sort((x, y) -> Double.compare(score(x, given.indexOf(x), now), score(y, given.indexOf(y), now)));
        return out;
    }

    private double score(InetSocketAddress a, int index, long now) {
        Stat st = stats.get(a);
        if (st != null && st.badUntil > now) return 1e6 + index;              // went silent recently: last
        if (st == null || st.rtt < 0) return 1e5 + index;                      // unknown: after the known ones, as given
        return st.rtt - (index == 0 ? HOME_BONUS_MS : 0);
    }

    /** How long to wait for this server before also asking the next one. */
    long hedgeFor(InetSocketAddress a) {
        Stat st = adaptive ? stats.get(a) : null;
        if (st == null || st.rtt < 0) return hedgeMs;
        return Math.max(MIN_HEDGE_MS, Math.min(hedgeMs, Math.round(st.rtt * 3)));
    }

    private void answered(InetSocketAddress a, long rtt) {
        Stat st = stats.computeIfAbsent(a, k -> new Stat());
        st.rtt = st.rtt < 0 ? rtt : st.rtt * 0.7 + rtt * 0.3;
        st.badUntil = 0;
    }

    private void silent(InetSocketAddress a) {
        stats.computeIfAbsent(a, k -> new Stat()).badUntil = System.currentTimeMillis() + PENALTY_MS;
    }

    public byte[] resolve(byte[] query, List<InetSocketAddress> given) throws IOException {
        if (given == null || given.isEmpty()) throw new IOException("no DNS servers");
        List<InetSocketAddress> servers = order(given);
        long[] sentAt = new long[servers.size()];
        try (DatagramSocket s = factory.create()) {
            long start = System.currentTimeMillis(), deadline = start + deadlineMs;
            int asked = 0;
            sentAt[asked] = start;
            send(s, query, servers.get(asked++));
            long nextHedge = start + hedgeFor(servers.get(0)), retransmitAt = start + retransmitMs;
            boolean retransmitted = false;
            byte[] servfail = null;
            byte[] buf = new byte[4096];
            while (true) {
                long now = System.currentTimeMillis();
                if (now >= deadline) {
                    for (int i = 0; i < asked; i++) silent(servers.get(i));
                    if (servfail != null) return servfail;
                    throw new SocketTimeoutException("no DNS answer in " + deadlineMs + " ms");
                }
                if (asked < servers.size() && now >= nextHedge) {
                    sentAt[asked] = now;
                    send(s, query, servers.get(asked++));
                    nextHedge = now + hedgeFor(servers.get(asked - 1));
                }
                if (!retransmitted && now >= retransmitAt) {
                    for (int i = 0; i < asked; i++) send(s, query, servers.get(i));
                    retransmitted = true;
                }
                long wake = deadline;
                if (asked < servers.size()) wake = Math.min(wake, nextHedge);
                if (!retransmitted) wake = Math.min(wake, retransmitAt);
                s.setSoTimeout((int) Math.max(1, wake - now));
                try {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    s.receive(p);
                    int len = p.getLength();
                    if (len < 12 || buf[0] != query[0] || buf[1] != query[1] || (buf[2] & 0x80) == 0) continue;
                    if (!fromAsked(p, servers, asked)) continue;         // not from a server we asked
                    byte[] ans = Arrays.copyOf(buf, len);
                    if ((ans[3] & 0x0F) == 2) {                           // SERVFAIL: try the others first
                        servfail = ans;
                        if (asked < servers.size()) {
                            sentAt[asked] = System.currentTimeMillis();
                            send(s, query, servers.get(asked++));
                            nextHedge = System.currentTimeMillis() + hedgeFor(servers.get(asked - 1));
                        }
                        continue;
                    }
                    int from = indexOf(p, servers, asked);
                    long t = System.currentTimeMillis();
                    if (from >= 0) answered(servers.get(from), t - sentAt[from]);
                    // Servers asked before the winner that still haven't answered: at least that slow, so they
                    // drop behind the winner (one late answer later pulls them back up).
                    for (int i = 0; i < from; i++) silentFor(servers.get(i), t - sentAt[i]);
                    return ans;
                } catch (SocketTimeoutException ignored) {
                    // Loop back to evaluate deadline/hedge/retransmit based on current time
                }
            }
        }
    }

    private void silentFor(InetSocketAddress a, long waited) {
        Stat st = stats.computeIfAbsent(a, k -> new Stat());
        st.rtt = Math.max(st.rtt, waited);   // at least this slow
    }

    private static int indexOf(DatagramPacket p, List<InetSocketAddress> servers, int asked) {
        for (int i = 0; i < asked; i++) {
            InetSocketAddress a = servers.get(i);
            if (a.getAddress().equals(p.getAddress()) && a.getPort() == p.getPort()) return i;
        }
        return -1;
    }

    private static boolean fromAsked(DatagramPacket p, List<InetSocketAddress> servers, int asked) {
        for (int i = 0; i < asked; i++) {
            InetSocketAddress a = servers.get(i);
            if (a.getAddress().equals(p.getAddress()) && a.getPort() == p.getPort()) return true;
        }
        return false;
    }

    private static void send(DatagramSocket s, byte[] q, InetSocketAddress to) {
        try {
            s.send(new DatagramPacket(q, q.length, to));
        } catch (IOException ignored) {
            // e.g. no route to this server right now; the others may still work
        }
    }
}
