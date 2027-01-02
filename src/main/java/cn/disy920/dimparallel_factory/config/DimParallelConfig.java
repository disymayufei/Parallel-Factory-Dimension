/*
 * Parallel Factory Dimension
 * 上游项目：minecraft-multicore-mod v1.7.0
 * https://github.com/miaotiao-lin/minecraft-multicore-mod/tree/v1.7.0
 * Copyright (c) 2026 MiaoTiao
 *
 * SPDX-License-Identifier: MIT AND GPL-3.0-only
 * 上游代码沿用 MIT 许可证；NeoForge 移植修改仅使用 GPL-3.0。
 * 原始授权及免责声明见 META-INF/MIT-LICENSE.txt。
 */

package cn.disy920.dimparallel_factory.config;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import com.mojang.logging.LogUtils;

public final class DimParallelConfig {
	private static final Logger LOGGER = LogUtils.getLogger();

	public static volatile boolean enabled = true;
	public static volatile boolean enabledInSingleplayer = false;
	public static volatile boolean isolatedFactoryTicks = false;
	public static volatile boolean independentFactoryTicks = false;
	public static volatile boolean independentPlayerTicks = false;
	public static volatile boolean cacheBlockEntityTickerPositions = true;
	public static volatile boolean overlapChunkWrites = true;
	public static volatile boolean overlapFactoryDataWrites = true;
	public static volatile int factoryRedstoneMemoryOrders = 16;
	public static volatile int factoryTransferBufferItems = 64;
	public static volatile int maxThreads = -1;
	public static volatile int maxChainedNeighborUpdates = 1000000;
	public static volatile int maxLoadedFactories = 20;
	public static volatile Set<ResourceLocation> mainThreadDimensions = Set.of();

	private DimParallelConfig() {
	}

	public static void load(final Path configDir) {
		Properties defaults = new Properties();
		defaults.setProperty("enabled", "true");
		defaults.setProperty("enabledInSingleplayer", "false");
		defaults.setProperty("isolatedFactoryTicks", "false");
		defaults.setProperty("independentFactoryTicks", "false");
		defaults.setProperty("independentPlayerTicks", "false");
		defaults.setProperty("cacheBlockEntityTickerPositions", "true");
		defaults.setProperty("overlapChunkWrites", "true");
		defaults.setProperty("overlapFactoryDataWrites", "true");
		defaults.setProperty("factoryRedstoneMemoryOrders", "16");
		defaults.setProperty("factoryTransferBufferItems", "64");
		defaults.setProperty("maxThreads", "-1");
		defaults.setProperty("maxChainedNeighborUpdates", "1000000");
		defaults.setProperty("maxLoadedFactories", "20");
		defaults.setProperty("mainThreadDimensions", "");

		Path file = cn.disy920.dimparallel_factory.ModIdentity.storage(configDir, ".properties");
		if (Files.notExists(file)) {
			try {
				Files.createDirectories(configDir);
				try (OutputStream out = Files.newOutputStream(file)) {
					defaults.store(out, "Parallel Factory Dimension configuration");
				}
			} catch (IOException e) {
				LOGGER.warn("[dimparallel_factory] Could not write default config", e);
			}
		}

		Properties loaded = new Properties();
		try (java.io.Reader reader = Files.newBufferedReader(file)) {
			loaded.load(reader);
		} catch (IOException e) {
			loaded.setProperty("factoryTransferBufferItems", "0");
			LOGGER.warn("[dimparallel_factory] Could not read config, disabling buffered belt transfers", e);
		}

		// 旧版本的 deferUnloadedChunkReads、handoffQueue 配置项已停用。Properties 会忽略未知键，因此旧配置文件仍可使用。
		enabled = bool(loaded.getProperty("enabled", defaults.getProperty("enabled")), true);
		enabledInSingleplayer = bool(loaded.getProperty("enabledInSingleplayer", "false"), false);
		isolatedFactoryTicks = bool(loaded.getProperty("isolatedFactoryTicks", "false"), false);
		if (isolatedFactoryTicks) {
			LOGGER.info("[dimparallel_factory] Isolated factory ticks: only empty factories without shared routes can run in parallel");
		}
		independentFactoryTicks = bool(loaded.getProperty("independentFactoryTicks", "false"), false);
		independentPlayerTicks = bool(loaded.getProperty("independentPlayerTicks", "false"), false);
		cacheBlockEntityTickerPositions = bool(loaded.getProperty("cacheBlockEntityTickerPositions", "true"), true);
		overlapChunkWrites = bool(loaded.getProperty("overlapChunkWrites", "true"), true);
		overlapFactoryDataWrites = bool(loaded.getProperty("overlapFactoryDataWrites", "true"), true);
		factoryRedstoneMemoryOrders = Math.clamp(ints(loaded.getProperty("factoryRedstoneMemoryOrders", "16"), 16), 0, 16);
		// An explicit invalid limit fails closed. Only a missing setting uses the default.
		factoryTransferBufferItems = Math.clamp(ints(loaded.getProperty("factoryTransferBufferItems",
			defaults.getProperty("factoryTransferBufferItems")), 0), 0, 64);
		if (factoryTransferBufferItems > 0) {
			LOGGER.warn("[dimparallel_factory] Buffered belt items up to {} per server. A crash before admission can lose these items. Delivery waits for durable admission.",
				factoryTransferBufferItems);
		}
		maxThreads = Math.max(-1, ints(loaded.getProperty("maxThreads", defaults.getProperty("maxThreads")), -1));
		maxChainedNeighborUpdates = ints(
			loaded.getProperty("maxChainedNeighborUpdates", defaults.getProperty("maxChainedNeighborUpdates")),
			1000000
		);
		maxLoadedFactories = ints(loaded.getProperty("maxLoadedFactories", "20"), 20);
		var selected = new HashSet<ResourceLocation>();
		for (String entry : loaded.getProperty("mainThreadDimensions", "").split(",")) {
			String name = entry.trim();
			if (name.isEmpty()) {
				continue;
			}
			ResourceLocation id = ResourceLocation.tryParse(name);
			if (id == null) {
				LOGGER.warn("[dimparallel_factory] Ignoring invalid mainThreadDimensions entry '{}'", name);
			} else {
				selected.add(id);
			}
		}
		mainThreadDimensions = Set.copyOf(selected);
		if (!mainThreadDimensions.isEmpty()) {
			LOGGER.info("[dimparallel_factory] Dimensions assigned to the server thread: {}", mainThreadDimensions);
		}
		if (maxLoadedFactories < 1) {
			LOGGER.warn("[dimparallel_factory] maxLoadedFactories must be positive; using 20");
			maxLoadedFactories = 20;
		}

		String sysEnabled = System.getProperty("dimparallel_factory.enabled", System.getProperty("dimparallel.enabled"));
		if (sysEnabled != null) {
			enabled = Boolean.parseBoolean(sysEnabled);
		}

		LOGGER.info(
			"[dimparallel_factory] enabled={} maxThreads={} maxChainedNeighborUpdates={} maxLoadedFactories={} independentFactoryTicks={} independentPlayerTicks={}",
			enabled,
			maxThreads,
			maxChainedNeighborUpdates,
			maxLoadedFactories,
			independentFactoryTicks,
			independentPlayerTicks
		);
	}

	private static boolean bool(final String value, final boolean fallback) {
		if (value == null) {
			return fallback;
		}
		return Boolean.parseBoolean(value.trim());
	}

	public static void saveSingleplayerSetting(Path configDir, boolean value) throws IOException {
		Path file = cn.disy920.dimparallel_factory.ModIdentity.storage(configDir, ".properties");
		Files.createDirectories(configDir);
		Properties settings = new Properties();
		if (Files.exists(file)) {
			try (var reader = Files.newBufferedReader(file)) {
				settings.load(reader);
			}
		}
		settings.setProperty("enabledInSingleplayer", Boolean.toString(value));
		Path temporary = Files.createTempFile(configDir, "dimparallel_factory-", ".tmp");
		try {
			try (var writer = Files.newBufferedWriter(temporary)) {
				settings.store(writer, "Parallel Factory Dimension configuration");
			}
			Files.move(temporary, file, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
				java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			enabledInSingleplayer = value;
		} finally {
			Files.deleteIfExists(temporary);
		}
	}

	private static int ints(final String value, final int fallback) {
		if (value == null) {
			return fallback;
		}
		try {
			return Integer.parseInt(value.trim());
		} catch (NumberFormatException e) {
			return fallback;
		}
	}
}
