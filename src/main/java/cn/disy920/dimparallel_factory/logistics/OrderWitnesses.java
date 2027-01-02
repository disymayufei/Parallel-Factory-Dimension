package cn.disy920.dimparallel_factory.logistics;

import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Verification uses only the receipt and the post-flush chunk, never a live block entity. */
final class OrderWitnesses {
    static final String MARKER = "dimparallel_factory_checkpoint";
    private static final List<String> LEGACY_PACKAGER = List.of(
        "id", "x", "y", "z", "NeoForgeData", "HeldBox", "QueuedExitingPackages");

    private OrderWitnesses() {}

    static boolean verify(CompoundTag chunk, List<CompoundTag> witnesses, boolean recovering) {
        if (witnesses.isEmpty()) { return false; }
        var expected = new HashMap<BlockPos, CompoundTag>();
        for (var witness : witnesses) {
            if (!witness.contains("pos", Tag.TAG_LONG)
                    || expected.put(BlockPos.of(witness.getLong("pos")), witness) != null) { return false; }
        }
        int matched = 0;
        for (var entry : chunk.getList("block_entities", Tag.TAG_COMPOUND)) {
            var block = (CompoundTag)entry;
            if (!block.contains("x", Tag.TAG_INT) || !block.contains("y", Tag.TAG_INT)
                    || !block.contains("z", Tag.TAG_INT)) { continue; }
            var pos = new BlockPos(block.getInt("x"), block.getInt("y"), block.getInt("z"));
            var witness = expected.get(pos);
            if (witness == null) {
                if (expected.containsKey(pos)) { return false; }
                continue;
            }
            if (witness.hasUUID("marker")) {
                var data = block.getCompound("NeoForgeData");
                if (!data.hasUUID(MARKER) || !data.getUUID(MARKER).equals(witness.getUUID("marker"))) { return false; }
            } else if (witness.contains("marker") || !legacyMatches(block, witness.getCompound("expected"), recovering)) {
                return false;
            }
            // Retain the key to detect ambiguous duplicate block records at this position.
            expected.put(pos, null);
            matched++;
        }
        return matched == expected.size();
    }

    private static boolean legacyMatches(CompoundTag block, CompoundTag expected, boolean recovering) {
        // Pre-async receipts used full block NBT instead of a post-mutation marker.
        if (recovering && expected.getString("id").equals("create:packager")) {
            for (String key : LEGACY_PACKAGER) {
                if (!Objects.equals(block.get(key), expected.get(key))) { return false; }
            }
            return expected.getCompound("NeoForgeData").hasUUID(MARKER);
        }
        var stored = block.copy();
        stored.remove("keepPacked");
        return stored.equals(expected);
    }
}
