package dawnwalker.dev.worldhopper.utilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Integration tests for the ownership/fencing rules against a real PostgreSQL.
 * Runs only when WH_TEST_JDBC_URL points at a DISPOSABLE database (the tables are dropped before every test).
 */
class DatabaseTest {

    private static final String JDBC_URL = System.getenv("WH_TEST_JDBC_URL");
    private static final String USER = envOr("WH_TEST_DB_USER", "postgres");
    private static final String PASSWORD = envOr("WH_TEST_DB_PASSWORD", "test");

    private static String envOr(String name, String fallback) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? fallback : v;
    }

    private final List<Database> opened = new ArrayList<>();
    private Database home;
    private Database other;

    @BeforeEach
    void setUp() throws SQLException {
        assumeTrue(JDBC_URL != null && !JDBC_URL.isBlank(), "WH_TEST_JDBC_URL not set: skipping database tests");
        sql("DROP TABLE IF EXISTS player_state_history, player_state, server_session CASCADE");
        home = open("homeworld");
        other = open("otherworld");
    }

    @AfterEach
    void tearDown() {
        opened.forEach(db -> db.close(5, TimeUnit.SECONDS));
    }

    private Database open(String serverName) {
        Database db = new Database(LoggerFactory.getLogger("test-" + serverName));
        db.configure(serverName, JDBC_URL, USER, PASSWORD);
        assertTrue(db.connectToDatabase(), "connect");
        assertTrue(db.beginSession(), "beginSession");
        opened.add(db);
        return db;
    }

    private static Connection connect() throws SQLException {
        return DriverManager.getConnection(JDBC_URL, USER, PASSWORD);
    }

    private static void sql(String statement) throws SQLException {
        try (Connection c = connect(); Statement s = c.createStatement()) {
            s.execute(statement);
        }
    }

    private static long count(String query, Object... args) throws SQLException {
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(query)) {
            for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static Object owner(UUID player) throws SQLException {
        try (Connection c = connect();
             PreparedStatement ps = c.prepareStatement("SELECT owner_session FROM player_state WHERE player_uuid = ?")) {
            ps.setObject(1, player);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "row exists");
                return rs.getObject(1);
            }
        }
    }

    private static byte[] inventory(UUID player) throws SQLException {
        try (Connection c = connect();
             PreparedStatement ps = c.prepareStatement("SELECT inventory FROM player_state WHERE player_uuid = ?")) {
            ps.setObject(1, player);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getBytes(1);
            }
        }
    }

    /** Makes a server look crashed: its heartbeat is older than the stale window. */
    private static void makeStale(Database db) throws SQLException {
        try (Connection c = connect();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE server_session SET last_seen = now() - interval '1 minute' WHERE session_id = ?")) {
            ps.setObject(1, db.getServerSession());
            ps.executeUpdate();
        }
    }

    private static PlayerState withItems(PlayerState claimed, byte[] items) {
        return new PlayerState(claimed.getUuid(), items, 3, 7, 0.5f, claimed.getEpoch());
    }

    // ---------------------------------------------------------------------------------------------------------

    @Test
    void newPlayerIsCreatedOwnedAndRoutedToTheClaimingServer() throws SQLException {
        UUID p = UUID.randomUUID();
        PlayerState s = other.claimPlayerState(p);

        assertNotNull(s);
        assertEquals(0, s.getEpoch());
        assertNull(s.getInventoryBytes());
        assertEquals(other.getServerSession(), owner(p));
        assertEquals("otherworld", other.getPlayerServerName(p), "INSERT path now sets server_name too");
    }

    @Test
    void appliedSaveUpdatesRowAndWritesOneHistoryRow() throws SQLException {
        UUID p = UUID.randomUUID();
        PlayerState s = home.claimPlayerState(p);

        assertEquals(SaveResult.SAVED, home.saveAndMaybeRelease(withItems(s, new byte[]{1, 2, 3}), false, "AUTOSAVE"));

        assertArrayEquals(new byte[]{1, 2, 3}, inventory(p));
        assertEquals(home.getServerSession(), owner(p), "not released");
        assertEquals(1, count("SELECT count(*) FROM player_state_history WHERE player_uuid = ?", p));
    }

    @Test
    void staleEpochIsRejectedAndLeavesNoHistory() throws SQLException {          // Problem B
        UUID p = UUID.randomUUID();
        PlayerState first = home.claimPlayerState(p);
        PlayerState second = home.claimPlayerState(p);                           // re-claim bumps the epoch
        assertEquals(first.getEpoch() + 1, second.getEpoch());

        assertEquals(SaveResult.REJECTED, home.saveAndMaybeRelease(withItems(first, new byte[]{9}), true, "QUIT"));

        assertNull(inventory(p), "row unchanged");
        assertEquals(0, count("SELECT count(*) FROM player_state_history"), "a rejected save must not look saved");
    }

    @Test
    void racingDuplicateTransferSavesApplyExactlyOnce() throws Exception {       // Problem A + B (§2.2)
        UUID p = UUID.randomUUID();
        PlayerState s = other.claimPlayerState(p);
        PlayerState loot = withItems(s, new byte[]{42});
        PlayerState empty = withItems(s, new byte[0]);

        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<SaveResult>> saves = new ArrayList<>();
        for (PlayerState st : List.of(loot, empty, empty, empty)) {
            saves.add(CompletableFuture.supplyAsync(() -> {
                try { start.await(); } catch (InterruptedException e) { throw new RuntimeException(e); }
                return other.saveAndMaybeRelease(st, true, "TRANSFER");
            }));
        }
        start.countDown();

        long saved = saves.stream().map(CompletableFuture::join).filter(SaveResult::saved).count();
        assertEquals(1, saved, "exactly one racing save may win");
        assertEquals(1, count("SELECT count(*) FROM player_state_history WHERE player_uuid = ?", p),
                "history only records the save that was applied");
        assertNull(owner(p), "released");
    }

    @Test
    void liveOwnerCannotBeStolenButCrashedOwnerCan() throws SQLException {       // Problem C
        UUID p = UUID.randomUUID();
        PlayerState homeClaim = home.claimPlayerState(p);

        assertNull(other.claimPlayerState(p), "homeworld's heartbeat is fresh: otherworld must wait");

        makeStale(home);                                                          // homeworld "crashed"
        PlayerState otherClaim = other.claimPlayerState(p);
        assertNotNull(otherClaim, "a dead owner's lease can be taken");
        assertEquals(homeClaim.getEpoch() + 1, otherClaim.getEpoch());

        assertEquals(SaveResult.REJECTED, home.saveAndMaybeRelease(homeClaim, false, "AUTOSAVE"),
                "the old owner is fenced out");
    }

    @Test
    void heartbeatKeepsOwnershipAlive() throws SQLException {
        UUID p = UUID.randomUUID();
        home.claimPlayerState(p);
        makeStale(home);

        assertTrue(home.heartbeat());
        assertNull(other.claimPlayerState(p), "after a heartbeat the owner is live again");
        assertEquals(1, count("SELECT count(*) FROM server_session WHERE session_id = ? AND last_seen > now() - interval '5 seconds'",
                home.getServerSession()));
    }

    @Test
    void heartbeatReportsADeletedSession() throws SQLException {
        try (Connection c = connect();
             PreparedStatement ps = c.prepareStatement("DELETE FROM server_session WHERE session_id = ?")) {
            ps.setObject(1, home.getServerSession());
            ps.executeUpdate();
        }
        assertFalse(home.heartbeat());
    }

    @Test
    void quitWithReleaseLetsTheOtherServerClaimImmediately() throws SQLException {
        UUID p = UUID.randomUUID();
        PlayerState s = home.claimPlayerState(p);
        assertEquals(SaveResult.SAVED, home.saveAndMaybeRelease(withItems(s, new byte[]{5}), true, "QUIT"));

        PlayerState next = other.claimPlayerState(p);
        assertNotNull(next, "no waiting: the lease was released");
        assertArrayEquals(new byte[]{5}, next.getInventoryBytes(), "and the saved items come with it");
    }

    @Test
    void sameServerCanReclaimItsOwnPlayer() {
        // Used by the transfer watchdog and by quick rejoins to the same server.
        UUID p = UUID.randomUUID();
        PlayerState a = home.claimPlayerState(p);
        PlayerState b = home.claimPlayerState(p);
        assertNotNull(b);
        assertEquals(a.getEpoch() + 1, b.getEpoch());
    }

    @Test
    void endSessionReleasesEverythingItOwned() throws SQLException {           // Problem D
        UUID p = UUID.randomUUID();
        home.claimPlayerState(p);

        assertTrue(home.endSession());

        assertNull(owner(p), "FK ON DELETE SET NULL released the player");
        assertNotNull(other.claimPlayerState(p));
        assertFalse(home.heartbeat(), "no session any more");
        assertEquals(SaveResult.ERROR, home.saveAndMaybeRelease(new PlayerState(p, null, 0, 0, 0, 0), true, "X"));
    }

    @Test
    void restartingAServerReleasesItsPreviousSessionsPlayers() throws SQLException {
        UUID p = UUID.randomUUID();
        home.claimPlayerState(p);

        Database restarted = open("homeworld");                                  // beginSession removes the old row

        assertNull(owner(p));
        assertEquals(1, count("SELECT count(*) FROM server_session WHERE server_name = 'homeworld'"));
        assertNotNull(restarted.claimPlayerState(p));
    }

    @Test
    void releaseIfOwnedIsFencedOnTheEpoch() throws SQLException {
        UUID p = UUID.randomUUID();
        PlayerState s = home.claimPlayerState(p);
        home.claimPlayerState(p); // epoch + 1

        assertFalse(home.releaseIfOwned(p, s.getEpoch()), "an old claim must not release a newer one");
        assertTrue(home.releaseIfOwned(p, s.getEpoch() + 1));
        assertNull(owner(p));
    }

    @Test
    void simultaneousClaimsFromBothServersHaveOneWinner() throws Exception {
        for (int i = 0; i < 20; i++) {
            UUID p = UUID.randomUUID();
            CountDownLatch start = new CountDownLatch(1);
            CompletableFuture<PlayerState> a = CompletableFuture.supplyAsync(() -> {
                try { start.await(); } catch (InterruptedException e) { throw new RuntimeException(e); }
                return home.claimPlayerState(p);
            });
            CompletableFuture<PlayerState> b = CompletableFuture.supplyAsync(() -> {
                try { start.await(); } catch (InterruptedException e) { throw new RuntimeException(e); }
                return other.claimPlayerState(p);
            });
            start.countDown();
            int winners = (a.join() != null ? 1 : 0) + (b.join() != null ? 1 : 0);
            assertEquals(1, winners, "round " + i);
        }
    }

    @Test
    void asyncSavesAreDrainedByClose() throws SQLException {
        UUID p = UUID.randomUUID();
        Database db = open("homeworld");
        PlayerState s = db.claimPlayerState(p);
        CompletableFuture<SaveResult> f = db.saveAndMaybeReleaseAsync(withItems(s, new byte[]{7}), true, "QUIT");

        db.close(5, TimeUnit.SECONDS);

        assertTrue(f.isDone(), "close() waits for queued saves");
        assertEquals(SaveResult.SAVED, f.join());
        assertArrayEquals(new byte[]{7}, inventory(p));
    }

    @Test
    void databaseWithoutSessionFailsSafelyInsteadOfThrowing() {
        Database never = new Database(LoggerFactory.getLogger("test-unconnected"));
        never.configure("homeworld", null, null, null);
        assertFalse(never.connectToDatabase());
        assertFalse(never.beginSession());

        UUID p = UUID.randomUUID();
        assertNull(never.claimPlayerState(p));
        assertEquals(SaveResult.ERROR, never.saveAndMaybeRelease(new PlayerState(p, null, 0, 0, 0, 0), true, "QUIT"));
        assertFalse(never.heartbeat());
        never.close(1, TimeUnit.SECONDS);
    }
}
