package com.itzbroxxz.autobrewer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.AbstractFurnaceScreenHandler;
import net.minecraft.screen.AnvilScreenHandler;
import net.minecraft.screen.CraftingScreenHandler;
import net.minecraft.screen.EnchantmentScreenHandler;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.SmithingScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class OrderExecutor {
	public record OrderAction(String type, String item, String bookHint,
	                          String potionId, PotionRecipeRegistry.Form form,
	                          PotionRecipeRegistry.Modifier modifier, int count) {
	}

	private final List<OrderAction> pending = new ArrayList<>();
	private final List<String> logLines = new ArrayList<>();
	private boolean running = false;
	private int cooldown = 0;
	private String status = "Idle";
	private Item fetchingItem = null;
	private BlockPos fetchingChest = null;
	private boolean waitingForBrew = false;
	private String lastOrderText = "";

	public boolean isRunning() {
		return running;
	}

	public String getStatus() {
		return status;
	}

	public List<String> getLogLines() {
		return logLines;
	}

	public void addLog(String line) {
		logLines.add(line);
		if (logLines.size() > 14) {
			logLines.remove(0);
		}
	}

	public void stop(MinecraftClient client, String message, boolean error) {
		running = false;
		pending.clear();
		fetchingItem = null;
		fetchingChest = null;
		waitingForBrew = false;
		cooldown = 0;
		AutoBrewerClient.NAVIGATOR.stop(client);
		status = error ? "Stopped (Alert)" : "Idle";
		if (message != null && !message.isEmpty()) {
			addLog(message);
			if (client.player != null) {
				client.player.sendMessage(Text.literal(message), false);
			}
		}
		if (error) {
			AutoBrewerClient.CONTROLLER.playAlertSound(client, SoundEvents.ENTITY_WITHER_SPAWN);
			AutoBrewerClient.WEBHOOK.sendAlert(AutoBrewerClient.CONTROLLER.getConfig(),
					"Order Alert", message != null ? message.replaceAll("§.", "") : "Order stopped with an error.");
		}
	}

	public void submitNaturalOrder(MinecraftClient client, String text) {
		if (text == null || text.isBlank()) return;
		lastOrderText = text;
		addLog("§bYou: §f" + text);
		status = "Thinking...";

		AutoBrewerClient.GEMINI.planOrderAsync(client, text, rawJson -> {
			client.execute(() -> applyPlanJson(client, rawJson));
		});
	}

	private void applyPlanJson(MinecraftClient client, String rawJson) {
		try {
			String cleaned = rawJson == null ? "" : rawJson.trim();
			if (cleaned.startsWith("```")) {
				int nl = cleaned.indexOf('\n');
				if (nl >= 0) cleaned = cleaned.substring(nl + 1);
				int endFence = cleaned.lastIndexOf("```");
				if (endFence >= 0) cleaned = cleaned.substring(0, endFence);
				cleaned = cleaned.trim();
			}
			int firstBrace = cleaned.indexOf('{');
			int lastBrace = cleaned.lastIndexOf('}');
			if (firstBrace >= 0 && lastBrace > firstBrace) {
				cleaned = cleaned.substring(firstBrace, lastBrace + 1);
			}
			JsonObject obj = JsonParser.parseString(cleaned).getAsJsonObject();
			String reply = obj.has("reply") ? obj.get("reply").getAsString() : "Plan ready.";
			addLog("§aAI: §f" + reply);
			if (client.player != null) {
				client.player.sendMessage(Text.literal("§b[Order AI] §f" + reply), false);
			}

			JsonArray actions = obj.getAsJsonArray("actions");
			if (actions == null || actions.isEmpty()) {
				status = "Waiting for order";
				return;
			}

			pending.clear();
			for (JsonElement el : actions) {
				JsonObject a = el.getAsJsonObject();
				String type = a.has("type") ? a.get("type").getAsString() : "";
				String item = a.has("item") ? a.get("item").getAsString() : "";
				String bookHint = a.has("book_hint") ? a.get("book_hint").getAsString() : "";
				String potionId = a.has("potion_id") ? a.get("potion_id").getAsString() : "strength";
				PotionRecipeRegistry.Form form = parseForm(a.has("form") ? a.get("form").getAsString() : "DRINKABLE");
				PotionRecipeRegistry.Modifier mod = parseModifier(a.has("modifier") ? a.get("modifier").getAsString() : "BASE");
				int count = a.has("count") ? a.get("count").getAsInt() : 3;
				pending.add(new OrderAction(type, item, bookHint, potionId, form, mod, Math.max(0, count)));
			}

			running = true;
			cooldown = 4;
			waitingForBrew = false;
			fetchingItem = null;
			status = "Executing (" + pending.size() + " steps)";
		} catch (Exception e) {
			String preview = rawJson == null ? "null" : rawJson.replace("\n", " ").trim();
			if (preview.length() > 90) preview = preview.substring(0, 89) + "…";
			stop(client, "§c[Order AI] " + preview, false);
		}
	}

	public void tick(MinecraftClient client) {
		if (!running) return;
		ClientPlayerEntity player = client.player;
		ClientPlayerInteractionManager interaction = client.interactionManager;
		if (player == null || interaction == null || client.world == null) {
			stop(client, null, false);
			return;
		}

		// Handle active walking via Baritone or built-in walker
		if (AutoBrewerClient.NAVIGATOR.isNavigating()) {
			status = "Walking to target...";
			AutoBrewerClient.NAVIGATOR.tick(client);
			return;
		}

		if (waitingForBrew) {
			if (!AutoBrewerClient.CONTROLLER.isEnabled()) {
				waitingForBrew = false;
				pending.remove(0);
			} else {
				status = "Brewing order...";
			}
			return;
		}

		if (cooldown > 0) {
			cooldown--;
			return;
		}

		// Handle fetching a missing item from an indexed chest across the base
		if (fetchingItem != null && fetchingChest != null) {
			tickFetchFromChest(client, player, interaction);
			return;
		}

		if (pending.isEmpty()) {
			running = false;
			status = "Completed";
			addLog("§aOrder completed!");
			if (player != null) {
				player.sendMessage(Text.literal("§a[Order AI] Order completed!"), false);
			}
			AutoBrewerClient.CONTROLLER.playAlertSound(client, SoundEvents.ENTITY_PLAYER_LEVELUP);
			AutoBrewerClient.WEBHOOK.sendAlert(AutoBrewerClient.CONTROLLER.getConfig(),
					"Order Completed", (lastOrderText.isBlank() ? "All queued AI steps finished!" : "Finished: " + lastOrderText));
			return;
		}

		OrderAction action = pending.get(0);
		AutoBrewerConfig cfg = AutoBrewerClient.CONTROLLER.getConfig();
		int delay = Math.max(2, cfg.clickDelayTicks);

		switch (action.type()) {
			case "craft" -> tickCraft(client, player, interaction, cfg, action, delay);
			case "enchant" -> tickEnchant(client, player, interaction, cfg, action, delay);
			case "anvil_combine" -> tickAnvil(client, player, interaction, cfg, action, delay);
			case "smith_netherite" -> tickSmith(client, player, interaction, cfg, action, delay);
			case "smelt" -> tickSmelt(client, player, interaction, cfg, action, delay);
			case "brew" -> {
				AutoBrewerController ctrl = AutoBrewerClient.CONTROLLER;
				ctrl.setSelection(action.potionId(), action.form(), action.modifier(), action.count());
				ctrl.start(client);
				waitingForBrew = true;
			}
			case "deposit" -> tickDeposit(client, player, interaction, cfg, delay);
			default -> pending.remove(0);
		}
	}

	private void tickCraft(MinecraftClient client, ClientPlayerEntity player,
	                       ClientPlayerInteractionManager interaction, AutoBrewerConfig cfg,
	                       OrderAction action, int delay) {
		CraftingRecipeRegistry.CraftRecipe recipe = CraftingRecipeRegistry.findById(action.item());
		if (recipe == null || recipe.upgradeToNetherite()) {
			pending.remove(0);
			return;
		}

		if (AutoBrewerController.countItemInPlayerInventory(client, recipe.outputItem()) > 0) {
			pending.remove(0);
			return;
		}

		// Check ingredients in inventory; fetch from BaseChestIndex if missing
		for (Map.Entry<Item, Integer> req : recipe.getIngredientCounts().entrySet()) {
			int have = AutoBrewerController.countItemInPlayerInventory(client, req.getKey());
			if (have < req.getValue()) {
				tryStartFetch(client, req.getKey(), "Missing " + PotionRecipeRegistry.getItemDisplayName(req.getKey())
						+ " (need " + req.getValue() + ", have " + have + ")");
				return;
			}
		}

		if (cfg.craftingTable == null) {
			stop(client, "§c[Order AI] Link a Crafting Table in Setup first!", true);
			return;
		}
		BlockPos pos = cfg.craftingTable.toBlockPos();
		if (player.squaredDistanceTo(Vec3d.ofCenter(pos)) > 4.5 * 4.5) {
			AutoBrewerClient.NAVIGATOR.navigateTo(client, pos, cfg.useBaritone);
			return;
		}
		if (!(player.currentScreenHandler instanceof CraftingScreenHandler handler)) {
			openBlock(interaction, player, pos);
			cooldown = 10;
			return;
		}

		status = "Crafting " + recipe.displayName() + "...";
		// If output slot 0 already has our item, take it!
		if (handler.getSlot(0).getStack().isOf(recipe.outputItem())) {
			interaction.clickSlot(handler.syncId, 0, 0, SlotActionType.QUICK_MOVE, player);
			player.closeHandledScreen();
			pending.remove(0);
			cooldown = delay + 2;
			return;
		}

		// Place 1 ingredient into the next empty required grid slot (slots 1..9)
		Item[] grid = recipe.grid();
		for (int i = 0; i < 9; i++) {
			Item needed = grid[i];
			if (needed == null) continue;
			if (handler.getSlot(i + 1).getStack().isOf(needed)) continue;
			int invSlot = findSlot(handler, 10, handler.slots.size(), needed);
			if (invSlot == -1) {
				player.closeHandledScreen();
				tryStartFetch(client, needed, "Missing " + PotionRecipeRegistry.getItemDisplayName(needed));
				return;
			}
			interaction.clickSlot(handler.syncId, invSlot, 0, SlotActionType.PICKUP, player);
			interaction.clickSlot(handler.syncId, i + 1, 1, SlotActionType.PICKUP, player);
			interaction.clickSlot(handler.syncId, invSlot, 0, SlotActionType.PICKUP, player);
			cooldown = delay;
			return;
		}
		cooldown = delay;
	}

	private void tickEnchant(MinecraftClient client, ClientPlayerEntity player,
	                         ClientPlayerInteractionManager interaction, AutoBrewerConfig cfg,
	                         OrderAction action, int delay) {
		CraftingRecipeRegistry.CraftRecipe recipe = CraftingRecipeRegistry.findById(action.item());
		if (recipe == null) {
			pending.remove(0);
			return;
		}
		if (AutoBrewerController.countItemInPlayerInventory(client, Items.LAPIS_LAZULI) < 3) {
			tryStartFetch(client, Items.LAPIS_LAZULI, "Missing Lapis Lazuli for Enchanting!");
			return;
		}
		if (player.experienceLevel < 1) {
			stop(client, "§c[Order AI] Not enough XP levels to enchant (need at least level 1).", true);
			return;
		}
		if (cfg.enchantingTable == null) {
			stop(client, "§c[Order AI] Link an Enchanting Table in Setup first!", true);
			return;
		}
		BlockPos pos = cfg.enchantingTable.toBlockPos();
		if (player.squaredDistanceTo(Vec3d.ofCenter(pos)) > 4.5 * 4.5) {
			AutoBrewerClient.NAVIGATOR.navigateTo(client, pos, cfg.useBaritone);
			return;
		}
		if (!(player.currentScreenHandler instanceof EnchantmentScreenHandler handler)) {
			openBlock(interaction, player, pos);
			cooldown = 10;
			return;
		}

		status = "Enchanting " + recipe.displayName() + "...";
		if (handler.getSlot(0).getStack().isEmpty()) {
			int itemSlot = findSlot(handler, 2, handler.slots.size(), recipe.outputItem());
			if (itemSlot == -1) {
				player.closeHandledScreen();
				stop(client, "§c[Order AI] Item to enchant not found in inventory: " + recipe.displayName(), true);
				return;
			}
			interaction.clickSlot(handler.syncId, itemSlot, 0, SlotActionType.QUICK_MOVE, player);
			cooldown = delay;
			return;
		}
		if (handler.getSlot(1).getStack().isEmpty()) {
			int lapisSlot = findSlot(handler, 2, handler.slots.size(), Items.LAPIS_LAZULI);
			if (lapisSlot == -1) {
				player.closeHandledScreen();
				tryStartFetch(client, Items.LAPIS_LAZULI, "Missing Lapis Lazuli!");
				return;
			}
			interaction.clickSlot(handler.syncId, lapisSlot, 0, SlotActionType.QUICK_MOVE, player);
			cooldown = delay;
			return;
		}

		// Pick the highest affordable enchantment button (2 -> 1 -> 0)
		for (int btnId = 2; btnId >= 0; btnId--) {
			int reqLevel = handler.enchantmentPower[btnId];
			if (reqLevel > 0 && player.experienceLevel >= reqLevel) {
				interaction.clickButton(handler.syncId, btnId);
				interaction.clickSlot(handler.syncId, 0, 0, SlotActionType.QUICK_MOVE, player);
				player.closeHandledScreen();
				pending.remove(0);
				cooldown = delay + 4;
				return;
			}
		}

		player.closeHandledScreen();
		stop(client, "§c[Order AI] XP level too low for available enchants (you have lvl " + player.experienceLevel + ").", true);
	}

	private void tickAnvil(MinecraftClient client, ClientPlayerEntity player,
	                       ClientPlayerInteractionManager interaction, AutoBrewerConfig cfg,
	                       OrderAction action, int delay) {
		CraftingRecipeRegistry.CraftRecipe recipe = CraftingRecipeRegistry.findById(action.item());
		if (recipe == null) {
			pending.remove(0);
			return;
		}
		if (AutoBrewerController.countItemInPlayerInventory(client, Items.ENCHANTED_BOOK) == 0) {
			BlockPos bookChest = AutoBrewerClient.CHEST_INDEX.findChestWithEnchantedBook(action.bookHint());
			if (bookChest != null) {
				fetchingItem = Items.ENCHANTED_BOOK;
				fetchingChest = bookChest;
				return;
			}
			// No matching book in entire base index — log gently and continue to next step (e.g. Smithing!)
			addLog("§e[Order AI] No matching Enchanted Book (" + action.bookHint() + ") found in base; skipping anvil step.");
			if (client.player != null) {
				client.player.sendMessage(Text.literal("§e[Order AI] No matching Enchanted Book (" + action.bookHint() + ") in chests — continuing."), false);
			}
			pending.remove(0);
			return;
		}
		if (cfg.anvil == null) {
			addLog("§e[Order AI] No Anvil linked — skipping book combine.");
			pending.remove(0);
			return;
		}
		BlockPos pos = cfg.anvil.toBlockPos();
		if (player.squaredDistanceTo(Vec3d.ofCenter(pos)) > 4.5 * 4.5) {
			AutoBrewerClient.NAVIGATOR.navigateTo(client, pos, cfg.useBaritone);
			return;
		}
		if (!(player.currentScreenHandler instanceof AnvilScreenHandler handler)) {
			openBlock(interaction, player, pos);
			cooldown = 10;
			return;
		}

		status = "Combining in Anvil...";
		if (!handler.getSlot(2).getStack().isEmpty()) {
			if (player.experienceLevel < handler.getLevelCost()) {
				player.closeHandledScreen();
				stop(client, "§c[Order AI] Need XP level " + handler.getLevelCost() + " for Anvil combine.", true);
				return;
			}
			interaction.clickSlot(handler.syncId, 2, 0, SlotActionType.QUICK_MOVE, player);
			player.closeHandledScreen();
			pending.remove(0);
			cooldown = delay + 2;
			return;
		}
		if (handler.getSlot(0).getStack().isEmpty()) {
			int gearSlot = findSlot(handler, 3, handler.slots.size(), recipe.outputItem());
			if (gearSlot == -1) {
				player.closeHandledScreen();
				pending.remove(0);
				return;
			}
			interaction.clickSlot(handler.syncId, gearSlot, 0, SlotActionType.QUICK_MOVE, player);
			cooldown = delay;
			return;
		}
		if (handler.getSlot(1).getStack().isEmpty()) {
			int bookSlot = findSlot(handler, 3, handler.slots.size(), Items.ENCHANTED_BOOK);
			if (bookSlot == -1) {
				player.closeHandledScreen();
				pending.remove(0);
				return;
			}
			interaction.clickSlot(handler.syncId, bookSlot, 0, SlotActionType.QUICK_MOVE, player);
			cooldown = delay;
			return;
		}
		cooldown = delay;
	}

	private void tickSmith(MinecraftClient client, ClientPlayerEntity player,
	                       ClientPlayerInteractionManager interaction, AutoBrewerConfig cfg,
	                       OrderAction action, int delay) {
		CraftingRecipeRegistry.CraftRecipe recipe = CraftingRecipeRegistry.findById(action.item());
		if (recipe == null || !recipe.upgradeToNetherite()) {
			pending.remove(0);
			return;
		}
		if (AutoBrewerController.countItemInPlayerInventory(client, Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE) == 0) {
			tryStartFetch(client, Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE, "Missing Netherite Upgrade Template!");
			return;
		}
		if (AutoBrewerController.countItemInPlayerInventory(client, Items.NETHERITE_INGOT) == 0) {
			tryStartFetch(client, Items.NETHERITE_INGOT, "Missing Netherite Ingot!");
			return;
		}
		if (AutoBrewerController.countItemInPlayerInventory(client, recipe.baseDiamondItem()) == 0) {
			stop(client, "§c[Order AI] Missing base item: " + PotionRecipeRegistry.getItemDisplayName(recipe.baseDiamondItem()), true);
			return;
		}
		if (cfg.smithingTable == null) {
			stop(client, "§c[Order AI] Link a Smithing Table in Setup first!", true);
			return;
		}
		BlockPos pos = cfg.smithingTable.toBlockPos();
		if (player.squaredDistanceTo(Vec3d.ofCenter(pos)) > 4.5 * 4.5) {
			AutoBrewerClient.NAVIGATOR.navigateTo(client, pos, cfg.useBaritone);
			return;
		}
		if (!(player.currentScreenHandler instanceof SmithingScreenHandler handler)) {
			openBlock(interaction, player, pos);
			cooldown = 10;
			return;
		}

		status = "Upgrading to " + recipe.displayName() + "...";
		if (!handler.getSlot(3).getStack().isEmpty()) {
			interaction.clickSlot(handler.syncId, 3, 0, SlotActionType.QUICK_MOVE, player);
			player.closeHandledScreen();
			pending.remove(0);
			cooldown = delay + 2;
			return;
		}
		if (handler.getSlot(0).getStack().isEmpty()) {
			int tplSlot = findSlot(handler, 4, handler.slots.size(), Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE);
			if (tplSlot != -1) interaction.clickSlot(handler.syncId, tplSlot, 0, SlotActionType.QUICK_MOVE, player);
			cooldown = delay;
			return;
		}
		if (handler.getSlot(1).getStack().isEmpty()) {
			int baseSlot = findSlot(handler, 4, handler.slots.size(), recipe.baseDiamondItem());
			if (baseSlot != -1) interaction.clickSlot(handler.syncId, baseSlot, 0, SlotActionType.QUICK_MOVE, player);
			cooldown = delay;
			return;
		}
		if (handler.getSlot(2).getStack().isEmpty()) {
			int ingotSlot = findSlot(handler, 4, handler.slots.size(), Items.NETHERITE_INGOT);
			if (ingotSlot != -1) interaction.clickSlot(handler.syncId, ingotSlot, 0, SlotActionType.QUICK_MOVE, player);
			cooldown = delay;
		}
	}

	private void tickDeposit(MinecraftClient client, ClientPlayerEntity player,
	                         ClientPlayerInteractionManager interaction, AutoBrewerConfig cfg, int delay) {
		if (cfg.outputChest == null) {
			pending.remove(0);
			return;
		}
		BlockPos pos = cfg.outputChest.toBlockPos();
		if (player.squaredDistanceTo(Vec3d.ofCenter(pos)) > 4.5 * 4.5) {
			AutoBrewerClient.NAVIGATOR.navigateTo(client, pos, cfg.useBaritone);
			return;
		}
		if (!(player.currentScreenHandler instanceof GenericContainerScreenHandler handler)) {
			openBlock(interaction, player, pos);
			cooldown = 10;
			return;
		}
		player.closeHandledScreen();
		pending.remove(0);
		cooldown = delay;
	}

	private void tryStartFetch(MinecraftClient client, Item item, String fallbackError) {
		BlockPos chest = AutoBrewerClient.CHEST_INDEX.findBestChestForItem(item);
		if (chest == null && AutoBrewerClient.CONTROLLER.getConfig().supplyChest != null) {
			chest = AutoBrewerClient.CONTROLLER.getConfig().supplyChest.toBlockPos();
		}
		if (chest != null) {
			fetchingItem = item;
			fetchingChest = chest;
			status = "Fetching " + PotionRecipeRegistry.getItemDisplayName(item) + "...";
			return;
		}
		stop(client, "§c[Order AI] " + fallbackError + " (not found in indexed chests!)", true);
	}

	private void tickFetchFromChest(MinecraftClient client, ClientPlayerEntity player,
	                                ClientPlayerInteractionManager interaction) {
		AutoBrewerConfig cfg = AutoBrewerClient.CONTROLLER.getConfig();
		if (player.squaredDistanceTo(Vec3d.ofCenter(fetchingChest)) > 4.5 * 4.5) {
			AutoBrewerClient.NAVIGATOR.navigateTo(client, fetchingChest, cfg.useBaritone);
			return;
		}
		if (!(player.currentScreenHandler instanceof GenericContainerScreenHandler container)) {
			openBlock(interaction, player, fetchingChest);
			cooldown = 10;
			return;
		}
		AutoBrewerClient.CHEST_INDEX.recordContainer(fetchingChest, container);
		int containerSlots = container.getRows() * 9;
		for (int i = 0; i < containerSlots; i++) {
			if (container.getSlot(i).getStack().isOf(fetchingItem)) {
				interaction.clickSlot(container.syncId, i, 0, SlotActionType.QUICK_MOVE, player);
				player.closeHandledScreen();
				fetchingItem = null;
				fetchingChest = null;
				cooldown = cfg.clickDelayTicks + 2;
				return;
			}
		}
		String missingName = PotionRecipeRegistry.getItemDisplayName(fetchingItem);
		player.closeHandledScreen();
		stop(client, "§c[Order AI] Out of " + missingName + " in base chests!", true);
	}

	private static void openBlock(ClientPlayerInteractionManager interaction, ClientPlayerEntity player, BlockPos pos) {
		interaction.interactBlock(player, Hand.MAIN_HAND, new BlockHitResult(Vec3d.ofCenter(pos), Direction.UP, pos, false));
	}

	private static int findSlot(net.minecraft.screen.ScreenHandler handler, int start, int end, Item item) {
		for (int i = start; i < end; i++) {
			if (handler.getSlot(i).getStack().isOf(item)) return i;
		}
		return -1;
	}

	private static PotionRecipeRegistry.Form parseForm(String s) {
		try {
			return PotionRecipeRegistry.Form.valueOf(s.trim().toUpperCase());
		} catch (Exception e) {
			return PotionRecipeRegistry.Form.DRINKABLE;
		}
	}

	private static PotionRecipeRegistry.Modifier parseModifier(String s) {
		try {
			return PotionRecipeRegistry.Modifier.valueOf(s.trim().toUpperCase());
		} catch (Exception e) {
			return PotionRecipeRegistry.Modifier.BASE;
		}
	}

	private void tickSmelt(MinecraftClient client, ClientPlayerEntity player,
	                       ClientPlayerInteractionManager interaction, AutoBrewerConfig cfg,
	                       OrderAction action, int delay) {
		Item inputItem = resolveSmeltInput(action.item());
		Item outputItem = resolveSmeltOutput(action.item());
		if (inputItem == Items.AIR || outputItem == Items.AIR) {
			pending.remove(0);
			return;
		}

		int targetAmt = Math.max(1, action.count());
		int haveOutput = AutoBrewerController.countItemInPlayerInventory(client, outputItem);
		if (haveOutput >= targetAmt) {
			pending.remove(0);
			return;
		}

		if (cfg.furnace == null) {
			stop(client, "§c[Order AI] Link a Furnace / Blast Furnace in Setup (or run Auto-Scan)!", true);
			return;
		}

		if (!(player.currentScreenHandler instanceof AbstractFurnaceScreenHandler)) {
			if (AutoBrewerController.countItemInPlayerInventory(client, inputItem) <= 0) {
				tryStartFetch(client, inputItem, "Missing " + PotionRecipeRegistry.getItemDisplayName(inputItem) + " for smelting");
				return;
			}
			BlockPos pos = cfg.furnace.toBlockPos();
			if (player.squaredDistanceTo(Vec3d.ofCenter(pos)) > 4.5 * 4.5) {
				AutoBrewerClient.NAVIGATOR.navigateTo(client, pos, cfg.useBaritone);
				return;
			}
			BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(pos), Direction.UP, pos, false);
			interaction.interactBlock(player, Hand.MAIN_HAND, hit);
			cooldown = delay;
			return;
		}

		AbstractFurnaceScreenHandler handler = (AbstractFurnaceScreenHandler) player.currentScreenHandler;
		status = "Smelting " + PotionRecipeRegistry.getItemDisplayName(inputItem) + "...";

		if (!handler.getSlot(2).getStack().isEmpty()) {
			interaction.clickSlot(handler.syncId, 2, 0, SlotActionType.QUICK_MOVE, player);
			cooldown = delay;
			return;
		}

		if (handler.getSlot(0).getStack().isEmpty()) {
			int inSlot = findSlotWithItem(handler, 3, inputItem);
			if (inSlot >= 0) {
				interaction.clickSlot(handler.syncId, inSlot, 0, SlotActionType.QUICK_MOVE, player);
				cooldown = delay;
				return;
			}
		}

		if (handler.getSlot(1).getStack().isEmpty()) {
			int fuelSlot = findFuelSlot(handler, 3);
			if (fuelSlot >= 0) {
				interaction.clickSlot(handler.syncId, fuelSlot, 0, SlotActionType.QUICK_MOVE, player);
				cooldown = delay;
				return;
			} else if (handler.getSlot(0).getStack().isEmpty()) {
				player.closeHandledScreen();
				pending.remove(0);
			} else {
				stop(client, "§c[Order AI] Furnace is out of fuel (coal/charcoal/blaze rod)!", true);
			}
			return;
		}

		if (handler.getSlot(0).getStack().isEmpty() && handler.getSlot(2).getStack().isEmpty()) {
			player.closeHandledScreen();
			pending.remove(0);
			return;
		}
		cooldown = delay;
	}

	private int findSlotWithItem(AbstractFurnaceScreenHandler handler, int startSlot, Item item) {
		for (int i = startSlot; i < handler.slots.size(); i++) {
			ItemStack s = handler.getSlot(i).getStack();
			if (!s.isEmpty() && s.isOf(item)) return i;
		}
		return -1;
	}

	private int findFuelSlot(AbstractFurnaceScreenHandler handler, int startSlot) {
		Item[] fuels = {Items.COAL, Items.CHARCOAL, Items.COAL_BLOCK, Items.BLAZE_ROD, Items.LAVA_BUCKET, Items.OAK_PLANKS};
		for (Item fuel : fuels) {
			int idx = findSlotWithItem(handler, startSlot, fuel);
			if (idx >= 0) return idx;
		}
		return -1;
	}

	private Item resolveSmeltInput(String key) {
		String k = key == null ? "" : key.toLowerCase();
		if (k.contains("iron")) return Items.RAW_IRON;
		if (k.contains("gold")) return Items.RAW_GOLD;
		if (k.contains("copper")) return Items.RAW_COPPER;
		if (k.contains("debris") || k.contains("netherite") || k.contains("scrap")) return Items.ANCIENT_DEBRIS;
		if (k.contains("sand") || k.contains("glass")) return Items.SAND;
		if (k.contains("cobble") || k.contains("stone")) return Items.COBBLESTONE;
		return Items.AIR;
	}

	private Item resolveSmeltOutput(String key) {
		String k = key == null ? "" : key.toLowerCase();
		if (k.contains("iron")) return Items.IRON_INGOT;
		if (k.contains("gold")) return Items.GOLD_INGOT;
		if (k.contains("copper")) return Items.COPPER_INGOT;
		if (k.contains("debris") || k.contains("netherite") || k.contains("scrap")) return Items.NETHERITE_SCRAP;
		if (k.contains("sand") || k.contains("glass")) return Items.GLASS;
		if (k.contains("cobble") || k.contains("stone")) return Items.STONE;
		return Items.AIR;
	}
}
