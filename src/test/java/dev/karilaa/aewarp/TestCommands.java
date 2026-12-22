package dev.karilaa.aewarp;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

final class TestCommands {
    private TestCommands() {}

    static AeWarpPlugin loadClassic() {
        var config = new YamlConfiguration();
        config.set("hybrid-menus", false);
        return MockBukkit.loadWithConfig(AeWarpPlugin.class, config);
    }

    static void expectMessage(PlayerMock player, String fragment) {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        List<String> messages = new ArrayList<>();
        do {
            MockBukkit.getMock().getScheduler().performOneTick();
            for (var message = player.nextComponentMessage(); message != null; message = player.nextComponentMessage()) {
                String plain = PlainTextComponentSerializer.plainText().serialize(message);
                if (plain.contains(fragment)) return;
                messages.add(plain);
            }
            LockSupport.parkNanos(1_000_000);
        } while (System.nanoTime() < until);
        fail("Expected '" + fragment + "', received " + messages);
    }

    static void run(PlayerMock player, String command, String expected) {
        assertTrue(player.performCommand(command), command);
        expectMessage(player, expected);
    }
}
