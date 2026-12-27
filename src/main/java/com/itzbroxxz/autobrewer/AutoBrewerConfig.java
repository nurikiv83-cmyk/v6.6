package com.itzbroxxz.autobrewer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.math.BlockPos;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class AutoBrewerConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("autobrewer.json");

	public record BlockPosData(int x, int y, int z) {
		public static BlockPosData from(BlockPos pos) {
			return pos == null ? null : new BlockPosData(pos.getX(), pos.getY(), pos.getZ());
		}

		public BlockPos toBlockPos() {
			return new BlockPos(x, y, z);
		}
	}

	public record CustomOrderPreset(String name, String prompt) {
	}

	public String potionId = "strength";
	public PotionRecipeRegistry.Form form = PotionRecipeRegistry.Form.DRINKABLE;
	public PotionRecipeRegistry.Modifier modifier = PotionRecipeRegistry.Modifier.EXTENDED;
	public int targetCount = 0;

	public List<PotionRecipeRegistry.QueueEntryData> queue = new ArrayList<>();
	public List<CustomOrderPreset> customOrders = new ArrayList<>();

	// Linked base stations
	public List<BlockPosData> linkedStands = new ArrayList<>();
	public BlockPosData supplyChest = null;
	public BlockPosData outputChest = null;
	public BlockPosData waterSource = null;
	public BlockPosData craftingTable = null;
	public BlockPosData enchantingTable = null;
	public BlockPosData anvil = null;
	public BlockPosData smithingTable = null;
	public BlockPosData furnace = null;
	public BlockPosData safePoint = null;

	public int clickDelayTicks = 6;
	public float safetyHpThreshold = 14.0f;
	public boolean useBaritone = true;

	// v6 toggles & survival guardian
	public boolean hudOverlayEnabled = true;
	public boolean survivalGuardEnabled = true;
	public boolean autoEatEnabled = true;
	public int autoEatThreshold = 14;
	public float criticalHpThreshold = 8.0f;

	// v6 webhooks (optional, saved locally only)
	public String discordWebhookUrl = "";
	public String telegramBotToken = "";
	public String telegramChatId = "";

	// Gemini AI (supports new AQ. keys via x-goog-api-key header)
	public String geminiApiKey = "";
	public String geminiModel = "gemini-2.5-flash";
	public int aiCooldownSeconds = 8;

	public static AutoBrewerConfig load() {
		if (Files.exists(CONFIG_PATH)) {
			try {
				String json = Files.readString(CONFIG_PATH);
				AutoBrewerConfig cfg = GSON.fromJson(json, AutoBrewerConfig.class);
				if (cfg != null) {
					cfg.normalize();
					return cfg;
				}
			} catch (Exception ignored) {
			}
		}
		AutoBrewerConfig fresh = new AutoBrewerConfig();
		fresh.normalize();
		return fresh;
	}

	private void normalize() {
		if (potionId == null || potionId.isBlank()) potionId = "strength";
		if (form == null) form = PotionRecipeRegistry.Form.DRINKABLE;
		if (modifier == null) modifier = PotionRecipeRegistry.Modifier.BASE;
		if (targetCount < 0) targetCount = 0;
		if (queue == null) queue = new ArrayList<>();
		if (customOrders == null) customOrders = new ArrayList<>();
		if (customOrders.isEmpty()) {
			customOrders.add(new CustomOrderPreset("Max Netherite Helmet", "Craft, enchant, and upgrade a diamond helmet into netherite"));
			customOrders.add(new CustomOrderPreset("Smelt & Gear Up", "Smelt raw iron into ingots and craft a full iron armor set"));
		}
		if (linkedStands == null) linkedStands = new ArrayList<>();
		if (clickDelayTicks < 2) clickDelayTicks = 6;
		if (autoEatThreshold < 4 || autoEatThreshold > 19) autoEatThreshold = 14;
		if (criticalHpThreshold < 2.0f || criticalHpThreshold > 18.0f) criticalHpThreshold = 8.0f;
		if (discordWebhookUrl == null) discordWebhookUrl = "";
		if (telegramBotToken == null) telegramBotToken = "";
		if (telegramChatId == null) telegramChatId = "";
		if (geminiApiKey == null) geminiApiKey = "";
		if (geminiModel == null || geminiModel.isBlank()) geminiModel = "gemini-2.5-flash";
		if (aiCooldownSeconds < 2) aiCooldownSeconds = 8;
	}

	public void save() {
		try {
			Files.createDirectories(CONFIG_PATH.getParent());
			Files.writeString(CONFIG_PATH, GSON.toJson(this));
		} catch (IOException ignored) {
		}
	}
}
