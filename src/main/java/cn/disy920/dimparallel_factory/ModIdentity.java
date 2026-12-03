package cn.disy920.dimparallel_factory;

import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModIdentity {
    public static final String ID = "dimparallel_factory";
    public static final String LEGACY_ID = "dimparallel";

    private ModIdentity() {}

    public static Path storage(Path directory, String suffix) {
        Path legacy = directory.resolve(LEGACY_ID + suffix);
        return Files.notExists(legacy) ? directory.resolve(ID + suffix) : legacy;
    }

    static void addLegacyAliases(DeferredRegister<?> registry) {
        for (var entry : registry.getEntries()) {
            var target = entry.getId();
            registry.addAlias(ResourceLocation.fromNamespaceAndPath(LEGACY_ID, target.getPath()), target);
        }
    }
}
