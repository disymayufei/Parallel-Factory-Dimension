package cn.disy920.dimparallel_factory.freight;

import cn.disy920.dimparallel_factory.factory.FactoryService;
import cn.disy920.dimparallel_factory.freight.TerminalEntity.End;
import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FreightRouteTest {
    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private final UUID actor = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();
    private FactoryService factories;

    @BeforeEach
    void open(@TempDir Path directory) throws IOException {
        factories = FactoryService.open(directory.resolve("factories.dat"));
    }

    private String check(String from, String to, UUID sender, UUID receiver) {
        return FreightNetwork.routeDenial(factories, actor,
            new End(from, 123L, UUID.randomUUID(), true, sender),
            new End(to, 456L, UUID.randomUUID(), false, receiver));
    }

    @Test
    void differentDimensionsWorkEvenWhenNeitherIsAFactory() {
        assertNull(check(OVERWORLD, NETHER, actor, actor));
        assertNull(check(NETHER, OVERWORLD, actor, actor));
        assertNull(check("example:moon", "example:mars", actor, actor));
        assertEquals("same_dimension", check(OVERWORLD, OVERWORLD, actor, actor));
        assertEquals("denied", check(OVERWORLD, NETHER, other, actor));
        assertEquals("denied", check(OVERWORLD, NETHER, actor, other));
        assertEquals("denied", check(OVERWORLD, NETHER, null, actor));
    }

    @Test
    void comparesDimensionIdsEvenWhenFactoriesHaveTheSameOwner() throws IOException {
        String first = factories.ensureOwned(actor);
        String second = factories.addForPlayer(actor, 1, id -> false);
        assertNull(check(first, second, actor, actor));
        assertNull(check(second, first, actor, actor));
        assertEquals("same_dimension", check(first, first, actor, actor));
        assertNull(check(first, OVERWORLD, actor, actor));
        assertNull(check(OVERWORLD, first, actor, actor));
    }

    @Test
    void rechecksBothFactoryPermissionsAfterBinding() throws IOException {
        String first = factories.ensureOwned(other);
        String second = factories.addForPlayer(other, 1, id -> false);
        factories.setPermission(first, other, actor, "bind_terminal", true);
        factories.setPermission(second, other, actor, "bind_terminal", false);
        assertEquals("foreign_factory", check(first, second, actor, actor));
        factories.setPermission(second, other, actor, "bind_terminal", true);
        assertNull(check(first, second, other, other));
        assertNull(check(OVERWORLD, second, actor, other));
        factories.setPermission(first, other, actor, "bind_terminal", false);
        assertEquals("foreign_factory", check(first, second, actor, actor));
        assertEquals("foreign_factory", check(second, first, actor, actor));
    }
}
