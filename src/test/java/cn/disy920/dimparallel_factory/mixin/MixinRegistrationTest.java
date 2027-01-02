package cn.disy920.dimparallel_factory.mixin;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class MixinRegistrationTest {
    @Test
    void allRegisteredMixinsAreCompiledEvenWhenOptionalModsAreAbsent() throws Exception {
        var loader = getClass().getClassLoader();
        try (var stream = loader.getResourceAsStream("dimparallel_factory.mixins.json")) {
            assertNotNull(stream);
            var config = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            var prefix = config.get("package").getAsString() + ".";
            var entries = new HashSet<String>();
            entries.add(config.get("plugin").getAsString());
            for (String section : List.of("mixins", "client", "server")) {
                if (config.has(section)) {
                    for (var mixin : config.getAsJsonArray(section)) {
                        assertTrue(entries.add(prefix + mixin.getAsString()), "Duplicate mixin " + mixin);
                    }
                }
            }
            for (var entry : entries) {
                // Loading these classes would also resolve optional targets absent on a dedicated server.
                assertNotNull(loader.getResource(entry.replace('.', '/') + ".class"), "Missing " + entry);
            }
        }
    }
}
