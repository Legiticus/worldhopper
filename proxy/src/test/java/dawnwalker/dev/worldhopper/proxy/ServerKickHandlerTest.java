package dawnwalker.dev.worldhopper.proxy;

import com.velocitypowered.api.event.player.KickedFromServerEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import org.slf4j.helpers.NOPLogger;

import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs the real handler against real KickedFromServerEvent objects, starting from Velocity's own default
 * result (RedirectPlayer to the next 'try' server, which is what sent players to homeworld).
 */
class ServerKickHandlerTest {

    private final ServerKickHandler handler = new ServerKickHandler(NOPLogger.NOP_LOGGER);

    /** Minimal Player / RegisteredServer stand-ins: only the methods the handler calls are implemented. */
    private static <T> T stub(Class<T> type, Object... nameAndValue) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (p, m, args) -> {
            for (int i = 0; i < nameAndValue.length; i += 2) {
                if (m.getName().equals(nameAndValue[i])) return nameAndValue[i + 1];
            }
            switch (m.getName()) {
                case "equals": return p == args[0];
                case "hashCode": return System.identityHashCode(p);
                case "toString": return type.getSimpleName() + "-stub";
            }
            throw new UnsupportedOperationException(m.getName());
        }));
    }

    private static RegisteredServer server(String name, int port) {
        return stub(RegisteredServer.class, "getServerInfo", new ServerInfo(name, new InetSocketAddress("127.0.0.1", port)));
    }

    private static final RegisteredServer HOMEWORLD = server("homeworld", 25566);
    private static final RegisteredServer OTHERWORLD = server("otherworld", 25567);

    /**
     * @param kickedBy            the server that kicked / could not be reached
     * @param current             the server the player is connected to right now (null = none, first login)
     * @param duringServerConnect true while the player was still connecting to {@code kickedBy}
     */
    @SuppressWarnings("removal") // the 5-arg constructor is the one whose meaning is documented in 4.4.1
    private static KickedFromServerEvent event(RegisteredServer kickedBy, RegisteredServer current, Component reason,
                                               boolean duringServerConnect) {
        Optional<ServerConnection> connection = current == null ? Optional.empty()
                : Optional.of(stub(ServerConnection.class, "getServer", current));
        Player player = stub(Player.class, "getUsername", "Tester", "getCurrentServer", connection);

        // Velocity's default: redirect to the next 'try' server (homeworld). That is what moved players before.
        KickedFromServerEvent e = new KickedFromServerEvent(player, kickedBy, reason, duringServerConnect,
                KickedFromServerEvent.RedirectPlayer.create(HOMEWORLD));
        assertInstanceOf(KickedFromServerEvent.RedirectPlayer.class, e.getResult(), "precondition");
        return e;
    }

    private static String plain(Component c) {
        return PlainTextComponentSerializer.plainText().serialize(c);
    }

    @Test
    void otherworldShutdownDisconnectsInsteadOfRedirectingToHomeworld() {
        // Playing on otherworld, otherworld shuts down (the 00:18:27 case from the report)
        KickedFromServerEvent e = event(OTHERWORLD, OTHERWORLD, Component.text("Server closed"), false);

        handler.onKicked(e);

        var result = assertInstanceOf(KickedFromServerEvent.DisconnectPlayer.class, e.getResult());
        assertEquals("Server closed", plain(result.getReasonComponent()));
    }

    @Test
    void crashWithoutKickReasonDisconnectsWithAFriendlyMessage() {
        KickedFromServerEvent e = event(OTHERWORLD, OTHERWORLD, null, false);

        handler.onKicked(e);

        var result = assertInstanceOf(KickedFromServerEvent.DisconnectPlayer.class, e.getResult());
        assertTrue(plain(result.getReasonComponent()).contains("otherworld is unavailable"));
    }

    @Test
    void firstLoginToAnOfflineOtherworldDisconnectsInsteadOfFallingBackToHomeworld() {
        // The proxy routed a returning otherworld player to otherworld, but it is down: no current server yet
        KickedFromServerEvent e = event(OTHERWORLD, null, null, true);

        handler.onKicked(e);

        assertInstanceOf(KickedFromServerEvent.DisconnectPlayer.class, e.getResult());
    }

    @Test
    void failedPortalHopKeepsThePlayerOnTheirCurrentServer() {
        // On homeworld, portal sends them to otherworld, otherworld refuses/unreachable
        KickedFromServerEvent e = event(OTHERWORLD, HOMEWORLD, Component.text("Connection refused"), true);

        handler.onKicked(e);

        var result = assertInstanceOf(KickedFromServerEvent.Notify.class, e.getResult());
        assertEquals("Connection refused", plain(result.getMessageComponent()));
    }

    @Test
    void homeworldShutdownAlsoDisconnects() {
        KickedFromServerEvent e = event(HOMEWORLD, HOMEWORLD, Component.text("Server closed"), false);

        handler.onKicked(e);

        assertInstanceOf(KickedFromServerEvent.DisconnectPlayer.class, e.getResult());
    }
}
