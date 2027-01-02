package cn.disy920.dimparallel_factory.freight;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.ChunkPos;

/**
 * A forced withdrawal may outlive the last saved copy of a controller. Match only a
 * stamped transport in that controller, never an equal replacement or a nearby item.
 * Chunk loading may be asynchronous. No live world or block lookups on that path.
 */
final class BeltDebits {
    static final String SOURCE = "dimparallel_belt_debit";
    static final String TOKEN = "dimparallel_transport";
    private static final String ORIGINAL_SLOT = "dimparallel_original_slot";
    record Location(String dimension, ChunkPos chunk) {}
    record Legacy(int slot, CompoundTag carrier) {}
    record Claim(UUID token, BlockPos controller, CompoundTag stack, int before, Legacy legacy) {
        Claim(UUID token, BlockPos controller, CompoundTag stack) {
            this(token, controller, stack, count(stack), null);
        }
    }
    record Prepared(Location location, Claim claim) {}
    private final Map<Location, Map<UUID, Claim>> outstanding = new ConcurrentHashMap<>();
    private final Set<UUID> tracked = ConcurrentHashMap.newKeySet();
    private final Set<UUID> recovering = ConcurrentHashMap.newKeySet();

    // Masking a previously sent row on an old belt shifts the indices of the
    // survivors. A second crash can still find the original *unshifted* region.
    static Legacy legacy(int slot, CompoundTag record) {
        var copy = record.copy();
        if (copy.contains(ORIGINAL_SLOT, Tag.TAG_INT)) {
            slot = copy.getInt(ORIGINAL_SLOT);
            copy.remove(ORIGINAL_SLOT);
        }
        return new Legacy(slot, copy);
    }

    static int count(CompoundTag stack) {
        return stack.contains("count", Tag.TAG_ANY_NUMERIC) ? stack.getInt("count") : 1;
    }

    // A real partial extraction may have reduced a transport since its last
    // snapshot. Never match by item id alone or mutate either side's components.
    static boolean remainingOf(CompoundTag prior, CompoundTag current) {
        if (count(current) <= 0 || count(prior) < count(current)) {
            return false;
        }
        if (prior.equals(current)) {
            return true;
        }
        var left = prior.copy();
        var right = current.copy();
        left.remove("count");
        right.remove("count");
        return left.equals(right);
    }

    static void stamp(CompoundTag tag, String dimension, BlockPos controller, UUID token) {
        stamp(tag, dimension, controller, token, count(tag.getCompound("stack")), null);
    }

    static void stamp(CompoundTag tag, String dimension, BlockPos controller, UUID token, int before, Legacy legacy) {
        var source = new CompoundTag();
        source.putString("dimension", dimension);
        source.putLong("controller", controller.asLong());
        source.putUUID("token", token);
        source.putInt("before", before);
        if (legacy != null) {
            source.putInt("legacySlot", legacy.slot);
            source.put("legacy", legacy.carrier.copy());
        }
        tag.put(SOURCE, source);
    }

    Prepared prepare(CompoundTag tag) throws IOException {
        var source = tag.getCompound(SOURCE);
        var dimension = source.getString("dimension");
        if (!source.hasUUID("token") || !source.contains("controller", Tag.TAG_LONG)
                || dimension.isBlank() || ResourceLocation.tryParse(dimension) == null
                || tag.getCompound("stack").isEmpty()) {
            throw new IOException("Invalid belt withdrawal");
        }
        var pos = BlockPos.of(source.getLong("controller"));
        var key = new Location(dimension, new ChunkPos(pos));
        var token = source.getUUID("token");
        var payload = tag.getCompound("stack");
        int before = source.getInt("before");
        if (count(payload) <= 0 || before < count(payload)) {
            throw new IOException("Invalid belt snapshot count");
        }
        Legacy legacy = null;
        if (source.contains("legacy") || source.contains("legacySlot")) {
            var old = source.getCompound("legacy");
            if (!source.contains("legacySlot", Tag.TAG_INT) || source.getInt("legacySlot") < 0
                    || old.contains(TOKEN) || !old.contains("Pos", Tag.TAG_FLOAT)
                    || !old.contains("InSegment", Tag.TAG_INT) || !old.contains("Angle", Tag.TAG_INT)
                    || count(old.getCompound("Item")) != before || !remainingOf(old.getCompound("Item"), payload)) {
                throw new IOException("Invalid unmarked belt snapshot");
            }
            legacy = new Legacy(source.getInt("legacySlot"), old.copy());
        }
        var claim = new Claim(token, pos, payload.copy(), before, legacy);
        if (tracked.contains(token)) {
            throw new IOException("Duplicate belt withdrawal " + token);
        }
        return new Prepared(key, claim);
    }

    // Only the serialized admission writer publishes new tokens. Validate first,
    // so nothing after a successful force can reject a row and return its input.
    void publish(Prepared prepared) {
        outstanding.compute(prepared.location, (unused, entries) -> {
            tracked.add(prepared.claim.token);
            if (entries == null) {
                entries = new ConcurrentHashMap<>();
            }
            entries.put(prepared.claim.token, prepared.claim);
            return entries;
        });
    }

    UUID watch(CompoundTag tag) throws IOException {
        var prepared = prepare(tag);
        if (!recovering.add(prepared.claim.token)) {
            throw new IOException("Duplicate recovered transport " + prepared.claim.token);
        }
        publish(prepared);
        return prepared.claim.token;
    }

    boolean blocked(UUID token) {
        return token != null && recovering.contains(token);
    }

    boolean empty() {
        return outstanding.isEmpty();
    }

    boolean waiting(Set<UUID> tokens) {
        return !tokens.isEmpty() && !Collections.disjoint(tokens, tracked);
    }

    /** Before LevelChunk constructs its block entities. Never edit the saved item itself. */
    boolean reconcile(String dimension, ChunkPos chunk, CompoundTag image) throws IOException {
        var claims = outstanding.get(new Location(dimension, chunk));
        if (claims == null) {
            return false;
        }
        var snapshot = Map.copyOf(claims);
        var removed = scan(image, snapshot, true);
        // No receiver can expose a recovered debit until its old source is masked
        // or a disk read has established that the stamped copy is absent.
        snapshot.keySet().forEach(recovering::remove);
        return !removed.isEmpty();
    }

    private static ListTag rows(CompoundTag parent, String key) throws IOException {
        if (!(parent.get(key) instanceof ListTag records)
                || (!records.isEmpty() && records.getElementType() != Tag.TAG_COMPOUND)) {
            throw new IOException("Unreadable belt snapshot list " + key);
        }
        return records;
    }

    private static Set<UUID> scan(CompoundTag image, Map<UUID, Claim> claims, boolean remove) throws IOException {
        var seen = new HashSet<UUID>();
        var removals = new ArrayList<Runnable>();
        var controllers = new HashSet<BlockPos>();
        claims.values().forEach(claim -> controllers.add(claim.controller));
        var blocks = rows(image, "block_entities");
        for (int i = 0; i < blocks.size(); i++) {
            var block = blocks.getCompound(i);
            if (!"create:belt".equals(block.getString("id")) || !block.getBoolean("IsController")) {
                continue;
            }
            var pos = new BlockPos(block.getInt("x"), block.getInt("y"), block.getInt("z"));
            if (!controllers.contains(pos)) {
                continue;
            }
            var items = rows(block.getCompound("Inventory"), "Items");
            var mask = new BitSet();
            for (int j = items.size() - 1; j >= 0; j--) {
                var item = items.getCompound(j);
                Claim claim = null;
                if (item.hasUUID(TOKEN)) {
                    claim = claims.get(item.getUUID(TOKEN));
                } else if (item.contains(TOKEN)) {
                    throw new IOException("Unreadable belt token at " + pos);
                } else {
                    var original = legacy(j, item);
                    for (var candidate : claims.values()) {
                        var old = candidate.legacy;
                        if (old != null && candidate.controller.equals(pos) && old.equals(original)) {
                            if (claim != null) {
                                throw new IOException("Ambiguous unmarked belt transport at " + pos);
                            }
                            claim = candidate;
                        }
                    }
                }
                if (claim == null || !claim.controller.equals(pos)) {
                    continue;
                }
                var previous = item.getCompound("Item");
                if (count(previous) > claim.before || !remainingOf(previous, claim.stack) || !seen.add(claim.token)) {
                    throw new IOException("Conflicting belt transport " + claim.token + " at " + pos);
                }
                // We withdrew the ENTIRE remaining wrapper. Restoring the old
                // difference would also replay prior independent extractions.
                if (remove) {
                    mask.set(j);
                }
            }
            if (!mask.isEmpty()) {
                removals.add(() -> {
                    for (int j = items.size() - 1; j >= mask.nextSetBit(0); j--) {
                        var row = items.getCompound(j);
                        if (mask.get(j)) {
                            items.remove(j);
                        } else if (!row.contains(TOKEN) && !row.contains(ORIGINAL_SLOT)) {
                            row.putInt(ORIGINAL_SLOT, j);
                        }
                    }
                });
            }
        }
        removals.forEach(Runnable::run);
        return seen;
    }

    // A completed save alone isn't proof that an unloaded or failed chunk was written.
    // Read once per affected chunk, without loading it, after the flush. Never retire
    // a new debit on the strength of an older snapshot.
    Map<Location, Map<UUID, Claim>> snapshot() {
        if (empty()) {
            return Map.of();
        }
        var snapshot = new HashMap<Location, Map<UUID, Claim>>();
        outstanding.forEach((key, entries) -> snapshot.put(key, Map.copyOf(entries)));
        return snapshot;
    }

    CompletableFuture<Void> verify(MinecraftServer server, Map<Location, Map<UUID, Claim>> saved) {
        var reads = new ArrayList<CompletableFuture<Void>>();
        saved.forEach((key, snapshot) -> {
            var level = server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(key.dimension)));
            if (level == null) {
                return;
            }
            reads.add(level.getChunkSource().chunkMap.read(key.chunk).thenAccept(image -> {
                if (image.isPresent()) {
                    try {
                        confirm(key, snapshot, image.get());
                    } catch (IOException error) {
                        throw new java.util.concurrent.CompletionException(error);
                    }
                }
            }));
        });
        return CompletableFuture.allOf(reads.toArray(CompletableFuture[]::new));
    }

    void confirm(Location key, Map<UUID, Claim> snapshot, CompoundTag image) throws IOException {
        var stillSaved = scan(image, snapshot, false);
        outstanding.computeIfPresent(key, (unused, entries) -> {
            snapshot.forEach((token, claim) -> {
                if (!stillSaved.contains(token) && entries.remove(token, claim)) {
                    recovering.remove(token);
                    tracked.remove(token);
                }
            });
            return entries.isEmpty() ? null : entries;
        });
    }
}
