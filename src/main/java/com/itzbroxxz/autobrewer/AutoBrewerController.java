package com.itzbroxxz.autobrewer;

import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.potion.Potion;
import net.minecraft.potion.Potions;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.screen.BrewingStandScreenHandler;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.List;

public class AutoBrewerController {
	public enum LinkMode {
		NONE,
		STAND,
		SUPPLY_CHEST,
		OUTPUT_CHEST,
		WATER,
		CRAFTING,
		ENCHANTING,
		ANVIL,
		SMITHING,
		FURNACE,
		SAFE_POINT
	}

	private enum TaskPhase {
		BREW,
		PULL_SUPPLY,
		DEPOSIT_OUTPUT,
		FILL_WATER
	}

	private static final int[] BOTTLE_SLOTS = {0, 1, 2};
	private static final int INGREDIENT_SLOT = 3;
	private static final int FUEL_SLOT = 4;
	private static final int PLAYER_INV_START = 5;
	private static final int PLAYER_INV_END = 41; // exclusive (slots 5..40)

	private static final int REOPEN_COOLDOWN_TICKS = 30;
	private static final double MAX_REACH_SQ = 4.5 * 4.5;

	private final AutoBrewerConfig config = AutoBrewerConfig.load();

	// Strictly per-client-instance state (never shared across two Minecraft accounts)
	private boolean enabled = false;
	private int cooldown = 0;
	private int brewedCount = 0;
	private int standIndex = 0;
	private float lastKnownHealth = -1.0f;
	private BlockPos lastStandPos = null;
	private TaskPhase phase = TaskPhase.BREW;
	private Item neededSupplyItem = null;
	private boolean neededSupplyIsWater = false;
	private boolean runningQueue = false;
	private int supplyAttemptCounter = 0;
	private LinkMode linkMode = LinkMode.NONE;
	private String currentStatus = "Idle";

	public AutoBrewerConfig getConfig() {
		return config;
	}

	public boolean isEnabled() {
		return enabled;
	}

	public int getBrewedCount() {
		return brewedCount;
	}

	public String getCurrentStatus() {
		return currentStatus;
	}

	public LinkMode getLinkMode() {
		return linkMode;
	}

	public void setLinkMode(MinecraftClient client, LinkMode mode) {
		this.linkMode = mode;
		if (mode != LinkMode.NONE) {
			String prompt = switch (mode) {
				case STAND -> "Right-click a Brewing Stand to link it (up to 4).";
				case SUPPLY_CHEST -> "Right-click your Supply Chest (bottles & ingredients).";
				case OUTPUT_CHEST -> "Right-click your Output Chest (finished potions).";
				case WATER -> "Right-click a Water block or Cauldron.";
				case CRAFTING -> "Right-click your Crafting Table.";
				case ENCHANTING -> "Right-click your Enchanting Table.";
				case ANVIL -> "Right-click your Anvil.";
				case SMITHING -> "Right-click your Smithing Table.";
				case FURNACE -> "Right-click your Furnace, Blast Furnace, or Smoker.";
				case SAFE_POINT -> "Right-click a block to set your Safe Point for low-HP retreat.";
				default -> "";
			};
			sendMessage(client, "§7[BaseCore | " + getAccountName(client) + "] §f" + prompt);
		}
	}

	public boolean handleBlockLink(MinecraftClient client, BlockPos pos) {
		if (linkMode == LinkMode.NONE || client.world == null) {
			if (client.world != null && client.world.getBlockState(pos).isOf(Blocks.BREWING_STAND)) {
				this.lastStandPos = pos;
			}
			return false;
		}

		String acc = getAccountName(client);
		switch (linkMode) {
			case STAND -> {
				if (!client.world.getBlockState(pos).isOf(Blocks.BREWING_STAND)) {
					sendMessage(client, "§c[BaseCore | " + acc + "] That is not a Brewing Stand.");
					return true;
				}
				AutoBrewerConfig.BlockPosData data = AutoBrewerConfig.BlockPosData.from(pos);
				if (!config.linkedStands.contains(data)) {
					if (config.linkedStands.size() >= 4) {
						config.linkedStands.remove(0);
					}
					config.linkedStands.add(data);
				}
				this.lastStandPos = pos;
				config.save();
				sendMessage(client, "§a[BaseCore | " + acc + "] Linked stand " + pos.toShortString()
						+ " (" + config.linkedStands.size() + "/4).");
				linkMode = LinkMode.NONE;
				return true;
			}
			case SUPPLY_CHEST -> {
				config.supplyChest = AutoBrewerConfig.BlockPosData.from(pos);
				config.save();
				sendMessage(client, "§a[BaseCore | " + acc + "] Linked Supply Chest at " + pos.toShortString() + ".");
				linkMode = LinkMode.NONE;
				return true;
			}
			case OUTPUT_CHEST -> {
				config.outputChest = AutoBrewerConfig.BlockPosData.from(pos);
				config.save();
				sendMessage(client, "§a[BaseCore | " + acc + "] Linked Output Chest at " + pos.toShortString() + ".");
				linkMode = LinkMode.NONE;
				return true;
			}
			case WATER -> {
				config.waterSource = AutoBrewerConfig.BlockPosData.from(pos);
				config.save();
				sendMessage(client, "§a[BaseCore | " + acc + "] Linked Water Source at " + pos.toShortString() + ".");
				linkMode = LinkMode.NONE;
				return true;
			}
			case CRAFTING -> {
				config.craftingTable = AutoBrewerConfig.BlockPosData.from(pos);
				config.save();
				sendMessage(client, "§a[BaseCore | " + acc + "] Linked Crafting Table at " + pos.toShortString() + ".");
				linkMode = LinkMode.NONE;
				return true;
			}
			case ENCHANTING -> {
				config.enchantingTable = AutoBrewerConfig.BlockPosData.from(pos);
				config.save();
				sendMessage(client, "§a[BaseCore | " + acc + "] Linked Enchanting Table at " + pos.toShortString() + ".");
				linkMode = LinkMode.NONE;
				return true;
			}
			case ANVIL -> {
				config.anvil = AutoBrewerConfig.BlockPosData.from(pos);
				config.save();
				sendMessage(client, "§a[BaseCore | " + acc + "] Linked Anvil at " + pos.toShortString() + ".");
				linkMode = LinkMode.NONE;
				return true;
			}
			case SMITHING -> {
				config.smithingTable = AutoBrewerConfig.BlockPosData.from(pos);
				config.save();
				sendMessage(client, "§a[BaseCore | " + acc + "] Linked Smithing Table at " + pos.toShortString() + ".");
				linkMode = LinkMode.NONE;
				return true;
			}
			case FURNACE -> {
				config.furnace = AutoBrewerConfig.BlockPosData.from(pos);
				config.save();
				sendMessage(client, "§a[BaseCore | " + acc + "] Linked Furnace at " + pos.toShortString() + ".");
				linkMode = LinkMode.NONE;
				return true;
			}
			case SAFE_POINT -> {
				config.safePoint = AutoBrewerConfig.BlockPosData.from(pos);
				config.save();
				sendMessage(client, "§a[BaseCore | " + acc + "] Set Safe Point at " + pos.toShortString() + ".");
				linkMode = LinkMode.NONE;
				return true;
			}
			default -> {
				return false;
			}
		}
	}

	public void clearLinks(MinecraftClient client) {
		config.linkedStands.clear();
		config.supplyChest = null;
		config.outputChest = null;
		config.waterSource = null;
		config.craftingTable = null;
		config.enchantingTable = null;
		config.anvil = null;
		config.smithingTable = null;
		config.furnace = null;
		config.safePoint = null;
		config.save();
		sendMessage(client, "§7[BaseCore | " + getAccountName(client) + "] Cleared all linked blocks.");
	}

	public void autoScanNearbyStations(MinecraftClient client) {
		if (client.player == null || client.world == null) return;
		BlockPos origin = client.player.getBlockPos();
		String acc = getAccountName(client);

		int foundStands = 0;
		boolean foundCraft = false, foundEnchant = false, foundAnvil = false, foundSmith = false, foundFurnace = false, foundWater = false;

		double bestCraftSq = Double.MAX_VALUE;
		double bestEnchantSq = Double.MAX_VALUE;
		double bestAnvilSq = Double.MAX_VALUE;
		double bestSmithSq = Double.MAX_VALUE;
		double bestFurnaceSq = Double.MAX_VALUE;
		double bestWaterSq = Double.MAX_VALUE;

		BlockPos bestCraft = null, bestEnchant = null, bestAnvil = null, bestSmith = null, bestFurnace = null, bestWater = null;
		config.linkedStands.clear();

		for (int dx = -8; dx <= 8; dx++) {
			for (int dy = -3; dy <= 3; dy++) {
				for (int dz = -8; dz <= 8; dz++) {
					BlockPos pos = origin.add(dx, dy, dz);
					double dSq = origin.getSquaredDistance(pos);
					var state = client.world.getBlockState(pos);

					if (state.isOf(Blocks.BREWING_STAND)) {
						if (config.linkedStands.size() < 4) {
							config.linkedStands.add(AutoBrewerConfig.BlockPosData.from(pos));
							foundStands++;
						}
					} else if (state.isOf(Blocks.CRAFTING_TABLE) && dSq < bestCraftSq) {
						bestCraftSq = dSq;
						bestCraft = pos;
					} else if (state.isOf(Blocks.ENCHANTING_TABLE) && dSq < bestEnchantSq) {
						bestEnchantSq = dSq;
						bestEnchant = pos;
					} else if ((state.isOf(Blocks.ANVIL) || state.isOf(Blocks.CHIPPED_ANVIL) || state.isOf(Blocks.DAMAGED_ANVIL)) && dSq < bestAnvilSq) {
						bestAnvilSq = dSq;
						bestAnvil = pos;
					} else if (state.isOf(Blocks.SMITHING_TABLE) && dSq < bestSmithSq) {
						bestSmithSq = dSq;
						bestSmith = pos;
					} else if ((state.isOf(Blocks.FURNACE) || state.isOf(Blocks.BLAST_FURNACE) || state.isOf(Blocks.SMOKER)) && dSq < bestFurnaceSq) {
						bestFurnaceSq = dSq;
						bestFurnace = pos;
					} else if ((state.isOf(Blocks.WATER) || state.isOf(Blocks.WATER_CAULDRON)) && dSq < bestWaterSq) {
						bestWaterSq = dSq;
						bestWater = pos;
					}
				}
			}
		}

		if (bestCraft != null) { config.craftingTable = AutoBrewerConfig.BlockPosData.from(bestCraft); foundCraft = true; }
		if (bestEnchant != null) { config.enchantingTable = AutoBrewerConfig.BlockPosData.from(bestEnchant); foundEnchant = true; }
		if (bestAnvil != null) { config.anvil = AutoBrewerConfig.BlockPosData.from(bestAnvil); foundAnvil = true; }
		if (bestSmith != null) { config.smithingTable = AutoBrewerConfig.BlockPosData.from(bestSmith); foundSmith = true; }
		if (bestFurnace != null) { config.furnace = AutoBrewerConfig.BlockPosData.from(bestFurnace); foundFurnace = true; }
		if (bestWater != null) { config.waterSource = AutoBrewerConfig.BlockPosData.from(bestWater); foundWater = true; }

		config.save();
		sendMessage(client, "§a[BaseCore | " + acc + "] Auto-Scan complete (16x6x16): §f"
				+ foundStands + " stand(s), "
				+ (foundCraft ? "Craft ✓, " : "Craft -, ")
				+ (foundEnchant ? "Enchant ✓, " : "Enchant -, ")
				+ (foundAnvil ? "Anvil ✓, " : "Anvil -, ")
				+ (foundSmith ? "Smith ✓, " : "Smith -, ")
				+ (foundFurnace ? "Furnace ✓, " : "Furnace -, ")
				+ (foundWater ? "Water ✓." : "Water -."));
	}

	public PotionRecipeRegistry.PotionDef getSelectedPotion() {
		return PotionRecipeRegistry.getById(config.potionId);
	}

	public String getSelectedSummary() {
		PotionRecipeRegistry.PotionDef def = getSelectedPotion();
		PotionRecipeRegistry.Modifier mod = def.clampModifier(config.modifier);
		String modPart = mod == PotionRecipeRegistry.Modifier.BASE ? "" : (mod == PotionRecipeRegistry.Modifier.STRONG ? " II" : " (Long)");
		return def.displayName() + modPart + " • " + config.form.label;
	}

	public void setSelection(String potionId, PotionRecipeRegistry.Form form,
	                         PotionRecipeRegistry.Modifier modifier, int targetCount) {
		config.potionId = potionId;
		config.form = form;
		config.modifier = PotionRecipeRegistry.getById(potionId).clampModifier(modifier);
		config.targetCount = Math.max(0, targetCount);
		config.save();
	}

	public void addToQueue(PotionRecipeRegistry.QueueEntryData entry) {
		config.queue.add(entry);
		config.save();
	}

	public void removeFromQueue(int index) {
		if (index >= 0 && index < config.queue.size()) {
			config.queue.remove(index);
			config.save();
		}
	}

	public void clearQueue() {
		config.queue.clear();
		config.save();
	}

	public void loadKitAndStart(MinecraftClient client, PotionRecipeRegistry.KitPreset kit) {
		config.queue.clear();
		config.queue.addAll(kit.entries());
		config.save();
		startQueue(client);
	}

	public void startQueue(MinecraftClient client) {
		if (config.queue.isEmpty()) {
			sendMessage(client, "§c[BaseCore | " + getAccountName(client) + "] Queue is empty.");
			return;
		}
		runningQueue = true;
		PotionRecipeRegistry.QueueEntryData next = config.queue.remove(0);
		config.potionId = next.potionId();
		config.form = next.form();
		config.modifier = PotionRecipeRegistry.getById(next.potionId()).clampModifier(next.modifier());
		config.targetCount = Math.max(0, next.targetCount());
		config.save();
		start(client);
	}

	public void start(MinecraftClient client) {
		enabled = true;
		cooldown = 2;
		brewedCount = 0;
		phase = TaskPhase.BREW;
		neededSupplyItem = null;
		neededSupplyIsWater = false;
		supplyAttemptCounter = 0;
		lastKnownHealth = client.player != null ? client.player.getHealth() : -1.0f;
		currentStatus = "Starting...";
		sendMessage(client, "§a[BaseCore | " + getAccountName(client) + "] Started: §f" + getSelectedSummary()
				+ (config.targetCount > 0 ? " §7(Limit: " + config.targetCount + ")" : " §7(Unlimited)"));
	}

	public void toggle(MinecraftClient client) {
		if (enabled) {
			runningQueue = false;
			stop(client, "§c[BaseCore | " + getAccountName(client) + "] Stopped.", false, false);
		} else {
			runningQueue = false;
			start(client);
		}
	}

	public void stop(MinecraftClient client, String reason, boolean alertError, boolean alertDone) {
		enabled = false;
		cooldown = 0;
		phase = TaskPhase.BREW;
		neededSupplyItem = null;
		neededSupplyIsWater = false;
		currentStatus = alertDone ? "Completed" : (alertError ? "Alert" : "Stopped");
		if (reason != null && !reason.isEmpty()) {
			sendMessage(client, reason);
		}
		if (alertError) {
			playAlertSound(client, SoundEvents.ENTITY_WITHER_SPAWN);
		} else if (alertDone) {
			playAlertSound(client, SoundEvents.ENTITY_PLAYER_LEVELUP);
		}
	}

	public void playAlertSound(MinecraftClient client, SoundEvent sound) {
		if (client != null && client.getSoundManager() != null) {
			client.getSoundManager().play(PositionedSoundInstance.ui(sound, 1.0f));
		}
	}

	public void tick(MinecraftClient client) {
		if (!enabled) {
			return;
		}

		ClientPlayerEntity player = client.player;
		ClientPlayerInteractionManager interaction = client.interactionManager;
		if (player == null || interaction == null || client.world == null) {
			stop(client, null, false, false);
			return;
		}

		String acc = getAccountName(client);

		// Safety guard: pause & alert if player takes damage while AFK brewing
		float currentHp = player.getHealth();
		if (lastKnownHealth > 0 && currentHp < lastKnownHealth - 0.5f) {
			stop(client, "§c[BaseCore | " + acc + "] Took damage! Paused for safety.", true, false);
			return;
		}
		lastKnownHealth = currentHp;

		if (cooldown > 0) {
			cooldown--;
			return;
		}

		int clickDelay = Math.max(2, config.clickDelayTicks);

		switch (phase) {
			case PULL_SUPPLY -> handleSupplyPhase(client, player, interaction, acc, clickDelay);
			case DEPOSIT_OUTPUT -> handleDepositPhase(client, player, interaction, acc, clickDelay);
			case FILL_WATER -> handleFillWaterPhase(client, player, interaction, acc, clickDelay);
			case BREW -> handleBrewPhase(client, player, interaction, acc, clickDelay);
		}
	}

	private void handleSupplyPhase(MinecraftClient client, ClientPlayerEntity player,
	                               ClientPlayerInteractionManager interaction, String acc, int clickDelay) {
		if (config.supplyChest == null) {
			failMissingItem(client, acc);
			return;
		}
		BlockPos chestPos = config.supplyChest.toBlockPos();
		if (player.squaredDistanceTo(Vec3d.ofCenter(chestPos)) > MAX_REACH_SQ) {
			currentStatus = "Supply chest out of reach";
			cooldown = REOPEN_COOLDOWN_TICKS;
			return;
		}

		if (!(player.currentScreenHandler instanceof GenericContainerScreenHandler container)) {
			currentStatus = "Opening supply chest...";
			player.closeHandledScreen();
			openBlock(interaction, player, chestPos);
			cooldown = 12;
			return;
		}

		int containerSlots = container.getRows() * 9;
		int foundSlot = -1;

		if (neededSupplyIsWater) {
			// First look for ready Water Bottles; if none, grab empty Glass Bottles to fill later
			for (int i = 0; i < containerSlots; i++) {
				if (matchesBottle(container.getSlot(i).getStack(), Items.POTION, Potions.WATER)) {
					foundSlot = i;
					break;
				}
			}
			if (foundSlot == -1 && config.waterSource != null) {
				for (int i = 0; i < containerSlots; i++) {
					if (container.getSlot(i).getStack().isOf(Items.GLASS_BOTTLE)) {
						foundSlot = i;
						break;
					}
				}
			}
		} else if (neededSupplyItem != null) {
			for (int i = 0; i < containerSlots; i++) {
				if (container.getSlot(i).getStack().isOf(neededSupplyItem)) {
					foundSlot = i;
					break;
				}
			}
		}

		if (foundSlot != -1) {
			currentStatus = "Pulling supply...";
			interaction.clickSlot(container.syncId, foundSlot, 0, SlotActionType.QUICK_MOVE, player);
			supplyAttemptCounter = 0;
			player.closeHandledScreen();
			if (neededSupplyIsWater && countWaterBottlesInPlayerInventory(client) == 0
					&& countItemInPlayerInventory(client, Items.GLASS_BOTTLE) > 0
					&& config.waterSource != null) {
				phase = TaskPhase.FILL_WATER;
			} else {
				phase = TaskPhase.BREW;
			}
			neededSupplyItem = null;
			neededSupplyIsWater = false;
			cooldown = clickDelay + 4;
			return;
		}

		player.closeHandledScreen();
		failMissingItem(client, acc);
	}

	private void handleDepositPhase(MinecraftClient client, ClientPlayerEntity player,
	                                ClientPlayerInteractionManager interaction, String acc, int clickDelay) {
		if (config.outputChest == null) {
			stop(client, "§c[BaseCore | " + acc + "] Inventory is full!", true, false);
			return;
		}
		BlockPos chestPos = config.outputChest.toBlockPos();
		if (player.squaredDistanceTo(Vec3d.ofCenter(chestPos)) > MAX_REACH_SQ) {
			currentStatus = "Output chest out of reach";
			cooldown = REOPEN_COOLDOWN_TICKS;
			return;
		}

		if (!(player.currentScreenHandler instanceof GenericContainerScreenHandler container)) {
			currentStatus = "Opening output chest...";
			player.closeHandledScreen();
			openBlock(interaction, player, chestPos);
			cooldown = 12;
			return;
		}

		int containerSlots = container.getRows() * 9;
		PotionRecipeRegistry.PotionDef def = getSelectedPotion();
		List<PotionRecipeRegistry.BrewStep> steps = def.buildSteps(config.modifier, config.form);
		PotionRecipeRegistry.BrewStep finalStep = steps.get(steps.size() - 1);

		for (int i = containerSlots; i < container.slots.size(); i++) {
			ItemStack stack = container.getSlot(i).getStack();
			if (matchesBottle(stack, finalStep.outputBottleItem(), finalStep.outputPotion())) {
				boolean hasChestSpace = false;
				for (int c = 0; c < containerSlots; c++) {
					if (container.getSlot(c).getStack().isEmpty()) {
						hasChestSpace = true;
						break;
					}
				}
				if (!hasChestSpace) {
					player.closeHandledScreen();
					stop(client, "§c[BaseCore | " + acc + "] Output Chest is full!", true, false);
					return;
				}
				currentStatus = "Depositing potions...";
				interaction.clickSlot(container.syncId, i, 0, SlotActionType.QUICK_MOVE, player);
				cooldown = clickDelay;
				return;
			}
		}

		player.closeHandledScreen();
		phase = TaskPhase.BREW;
		cooldown = clickDelay + 4;
	}

	private void handleFillWaterPhase(MinecraftClient client, ClientPlayerEntity player,
	                                  ClientPlayerInteractionManager interaction, String acc, int clickDelay) {
		if (config.waterSource == null) {
			stop(client, "§c[BaseCore | " + acc + "] Out of Water Bottles (no water source linked).", true, false);
			return;
		}
		BlockPos waterPos = config.waterSource.toBlockPos();
		if (player.squaredDistanceTo(Vec3d.ofCenter(waterPos)) > MAX_REACH_SQ) {
			currentStatus = "Water source out of reach";
			cooldown = REOPEN_COOLDOWN_TICKS;
			return;
		}

		if (player.currentScreenHandler instanceof BrewingStandScreenHandler || player.currentScreenHandler instanceof GenericContainerScreenHandler) {
			player.closeHandledScreen();
			cooldown = 6;
			return;
		}

		// Ensure we hold an empty Glass Bottle in hotbar slot
		int glassHotbar = -1;
		for (int i = 0; i < 9; i++) {
			if (player.getInventory().getStack(i).isOf(Items.GLASS_BOTTLE)) {
				glassHotbar = i;
				break;
			}
		}
		if (glassHotbar == -1) {
			// Check main inventory for Glass Bottles
			int glassInv = -1;
			for (int i = 9; i < 36; i++) {
				if (player.getInventory().getStack(i).isOf(Items.GLASS_BOTTLE)) {
					glassInv = i;
					break;
				}
			}
			if (glassInv == -1) {
				phase = TaskPhase.BREW;
				cooldown = clickDelay;
				return;
			}
			interaction.clickSlot(player.playerScreenHandler.syncId, glassInv, 0, SlotActionType.SWAP, player);
			cooldown = clickDelay;
			return;
		}

		// Stop filling if we filled enough for a batch or inventory is nearly full
		if (countWaterBottlesInPlayerInventory(client) >= 9) {
			phase = TaskPhase.BREW;
			cooldown = clickDelay;
			return;
		}

		currentStatus = "Filling water bottles...";
		player.getInventory().setSelectedSlot(glassHotbar);
		openBlock(interaction, player, waterPos);
		interaction.interactItem(player, Hand.MAIN_HAND);
		cooldown = clickDelay + 2;
	}

	private void handleBrewPhase(MinecraftClient client, ClientPlayerEntity player,
	                             ClientPlayerInteractionManager interaction, String acc, int clickDelay) {
		if (!(player.currentScreenHandler instanceof BrewingStandScreenHandler handler)) {
			BlockPos nextStand = getNextReachableStand(client, player);
			if (nextStand != null) {
				currentStatus = "Opening stand...";
				openBlock(interaction, player, nextStand);
			} else {
				currentStatus = "Waiting (no stand in reach)";
			}
			cooldown = REOPEN_COOLDOWN_TICKS;
			return;
		}

		int syncId = handler.syncId;

		// Return any item stuck on cursor
		if (!handler.getCursorStack().isEmpty()) {
			int emptyInvSlot = findEmptyInventorySlot(handler);
			if (emptyInvSlot != -1) {
				clickSlot(interaction, syncId, emptyInvSlot, 0, SlotActionType.PICKUP, player);
				cooldown = clickDelay;
				return;
			}
			triggerDepositOrStop(client, acc);
			return;
		}

		// 1) If this stand is actively brewing, cycle to another linked stand if available
		if (handler.getBrewTime() > 0) {
			int seconds = (handler.getBrewTime() + 19) / 20;
			currentStatus = "Brewing... (" + seconds + "s)";
			if (config.linkedStands.size() > 1) {
				player.closeHandledScreen();
				standIndex = (standIndex + 1) % config.linkedStands.size();
				cooldown = 10;
			} else {
				cooldown = 5;
			}
			return;
		}

		// 2) Refill fuel (Blaze Powder)
		ItemStack fuelStack = handler.getSlot(FUEL_SLOT).getStack();
		if (handler.getFuel() <= 1 && fuelStack.isEmpty()) {
			int blazeSlot = findItemInInventory(handler, Items.BLAZE_POWDER);
			if (blazeSlot == -1) {
				requestSupply(client, Items.BLAZE_POWDER, false, acc);
				return;
			}
			currentStatus = "Refilling fuel...";
			moveOneItem(interaction, syncId, blazeSlot, FUEL_SLOT, player);
			cooldown = clickDelay;
			return;
		}

		PotionRecipeRegistry.PotionDef def = getSelectedPotion();
		List<PotionRecipeRegistry.BrewStep> steps = def.buildSteps(config.modifier, config.form);
		PotionRecipeRegistry.BrewStep finalStep = steps.get(steps.size() - 1);

		// 3) Collect finished potions
		for (int slot : BOTTLE_SLOTS) {
			ItemStack stack = handler.getSlot(slot).getStack();
			if (matchesBottle(stack, finalStep.outputBottleItem(), finalStep.outputPotion())) {
				if (findEmptyInventorySlot(handler) == -1) {
					triggerDepositOrStop(client, acc);
					return;
				}
				currentStatus = "Collecting potion...";
				clickSlot(interaction, syncId, slot, 0, SlotActionType.QUICK_MOVE, player);
				brewedCount++;
				cooldown = clickDelay;
				return;
			}
		}

		// 4) Inspect 3 bottle slots
		int emptyCount = 0;
		int firstEmptySlot = -1;
		int highestStepIndex = -2;
		int waterCount = 0;
		boolean hasUnknown = false;

		for (int slot : BOTTLE_SLOTS) {
			ItemStack stack = handler.getSlot(slot).getStack();
			if (stack.isEmpty()) {
				emptyCount++;
				if (firstEmptySlot == -1) firstEmptySlot = slot;
			} else if (matchesBottle(stack, Items.POTION, Potions.WATER)) {
				waterCount++;
				if (highestStepIndex < -1) highestStepIndex = -1;
			} else {
				int matched = matchStepIndex(stack, steps);
				if (matched != -1) {
					if (matched > highestStepIndex) highestStepIndex = matched;
				} else {
					hasUnknown = true;
				}
			}
		}

		if (hasUnknown) {
			stop(client, "§e[BaseCore | " + acc + "] Unknown potion in stand. Remove it and restart.", true, false);
			return;
		}

		// 5) Check batch limit / advance queue
		if (emptyCount == 3 && config.targetCount > 0 && brewedCount >= config.targetCount) {
			if (runningQueue && !config.queue.isEmpty()) {
				if (config.outputChest != null && hasFinishedPotionsInInventory(client, finalStep)) {
					phase = TaskPhase.DEPOSIT_OUTPUT;
					cooldown = clickDelay;
					return;
				}
				startQueue(client);
				return;
			}
			runningQueue = false;
			stop(client, "§a[BaseCore | " + acc + "] Completed! Brewed " + brewedCount + " potions.", false, true);
			return;
		}

		// 6) Load Water Bottles
		if (firstEmptySlot != -1 && highestStepIndex <= -1) {
			int remaining = config.targetCount > 0 ? (config.targetCount - brewedCount - waterCount) : 99;
			if (remaining > 0) {
				int waterSlot = findWaterBottleInInventory(handler);
				if (waterSlot != -1) {
					currentStatus = "Loading Water Bottle...";
					moveFullStack(interaction, syncId, waterSlot, firstEmptySlot, player);
					cooldown = clickDelay;
					return;
				}
			}
			if (emptyCount == 3) {
				if (config.targetCount > 0 && brewedCount >= config.targetCount) {
					if (runningQueue && !config.queue.isEmpty()) {
						startQueue(client);
						return;
					}
					runningQueue = false;
					stop(client, "§a[BaseCore | " + acc + "] Completed! Brewed " + brewedCount + " potions.", false, true);
					return;
				}
				if (countItemInPlayerInventory(client, Items.GLASS_BOTTLE) > 0 && config.waterSource != null) {
					player.closeHandledScreen();
					phase = TaskPhase.FILL_WATER;
					cooldown = clickDelay;
					return;
				}
				requestSupply(client, Items.POTION, true, acc);
				return;
			}
		}

		// 7) Next brewing ingredient step
		int nextStepIndex = highestStepIndex + 1;
		if (nextStepIndex < 0 || nextStepIndex >= steps.size()) {
			cooldown = 5;
			return;
		}

		PotionRecipeRegistry.BrewStep nextStep = steps.get(nextStepIndex);
		currentStatus = "Step " + (nextStepIndex + 1) + "/" + steps.size() + ": " + nextStep.ingredientName();

		ItemStack currentIngredient = handler.getSlot(INGREDIENT_SLOT).getStack();
		if (currentIngredient.isOf(nextStep.ingredient())) {
			cooldown = 8;
			return;
		}

		if (!currentIngredient.isEmpty()) {
			if (findEmptyInventorySlot(handler) == -1) {
				triggerDepositOrStop(client, acc);
				return;
			}
			clickSlot(interaction, syncId, INGREDIENT_SLOT, 0, SlotActionType.QUICK_MOVE, player);
			cooldown = clickDelay;
			return;
		}

		int ingSlot = findItemInInventory(handler, nextStep.ingredient());
		if (ingSlot == -1) {
			requestSupply(client, nextStep.ingredient(), false, acc);
			return;
		}

		moveOneItem(interaction, syncId, ingSlot, INGREDIENT_SLOT, player);
		cooldown = clickDelay;
	}

	private void requestSupply(MinecraftClient client, Item item, boolean isWater, String acc) {
		if (config.supplyChest != null && supplyAttemptCounter < 2) {
			supplyAttemptCounter++;
			neededSupplyItem = item;
			neededSupplyIsWater = isWater;
			phase = TaskPhase.PULL_SUPPLY;
			cooldown = 6;
		} else {
			neededSupplyItem = item;
			neededSupplyIsWater = isWater;
			failMissingItem(client, acc);
		}
	}

	private void failMissingItem(MinecraftClient client, String acc) {
		String name = neededSupplyIsWater ? "Water Bottles" : (neededSupplyItem != null ? PotionRecipeRegistry.getItemDisplayName(neededSupplyItem) : "ingredients");
		neededSupplyItem = null;
		neededSupplyIsWater = false;
		supplyAttemptCounter = 0;
		stop(client, "§c[BaseCore | " + acc + "] Out of " + name + "!", true, false);
	}

	private void triggerDepositOrStop(MinecraftClient client, String acc) {
		if (config.outputChest != null) {
			phase = TaskPhase.DEPOSIT_OUTPUT;
			cooldown = 6;
		} else {
			stop(client, "§c[BaseCore | " + acc + "] Inventory is full!", true, false);
		}
	}

	private BlockPos getNextReachableStand(MinecraftClient client, ClientPlayerEntity player) {
		if (client.world == null) return null;
		if (!config.linkedStands.isEmpty()) {
			int total = config.linkedStands.size();
			for (int i = 0; i < total; i++) {
				int idx = (standIndex + i) % total;
				BlockPos pos = config.linkedStands.get(idx).toBlockPos();
				if (client.world.getBlockState(pos).isOf(Blocks.BREWING_STAND)
						&& player.squaredDistanceTo(Vec3d.ofCenter(pos)) <= MAX_REACH_SQ) {
					standIndex = idx;
					return pos;
				}
			}
		}
		if (lastStandPos != null
				&& client.world.getBlockState(lastStandPos).isOf(Blocks.BREWING_STAND)
				&& player.squaredDistanceTo(Vec3d.ofCenter(lastStandPos)) <= MAX_REACH_SQ) {
			return lastStandPos;
		}
		return null;
	}

	private boolean hasFinishedPotionsInInventory(MinecraftClient client, PotionRecipeRegistry.BrewStep finalStep) {
		if (client.player == null) return false;
		for (int i = 0; i < client.player.getInventory().size(); i++) {
			if (matchesBottle(client.player.getInventory().getStack(i), finalStep.outputBottleItem(), finalStep.outputPotion())) {
				return true;
			}
		}
		return false;
	}

	private static void openBlock(ClientPlayerInteractionManager interaction, ClientPlayerEntity player, BlockPos pos) {
		BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(pos), Direction.UP, pos, false);
		interaction.interactBlock(player, Hand.MAIN_HAND, hit);
	}

	private static int matchStepIndex(ItemStack stack, List<PotionRecipeRegistry.BrewStep> steps) {
		for (int i = steps.size() - 1; i >= 0; i--) {
			PotionRecipeRegistry.BrewStep s = steps.get(i);
			if (matchesBottle(stack, s.outputBottleItem(), s.outputPotion())) {
				return i;
			}
		}
		return -1;
	}

	private static boolean matchesBottle(ItemStack stack, Item expectedItem, RegistryEntry<Potion> expectedPotion) {
		if (!stack.isOf(expectedItem)) {
			return false;
		}
		PotionContentsComponent contents = stack.get(DataComponentTypes.POTION_CONTENTS);
		return contents != null && contents.matches(expectedPotion);
	}

	public static String getAccountName(MinecraftClient client) {
		if (client.getSession() != null && client.getSession().getUsername() != null) {
			return client.getSession().getUsername();
		}
		return "Account";
	}

	private static int findWaterBottleInInventory(BrewingStandScreenHandler handler) {
		for (int i = PLAYER_INV_START; i < PLAYER_INV_END; i++) {
			if (matchesBottle(handler.getSlot(i).getStack(), Items.POTION, Potions.WATER)) {
				return i;
			}
		}
		return -1;
	}

	private static int findItemInInventory(BrewingStandScreenHandler handler, Item item) {
		for (int i = PLAYER_INV_START; i < PLAYER_INV_END; i++) {
			if (handler.getSlot(i).getStack().isOf(item)) {
				return i;
			}
		}
		return -1;
	}

	private static int findEmptyInventorySlot(BrewingStandScreenHandler handler) {
		for (int i = PLAYER_INV_START; i < PLAYER_INV_END; i++) {
			if (handler.getSlot(i).getStack().isEmpty()) {
				return i;
			}
		}
		return -1;
	}

	public static int countItemInPlayerInventory(MinecraftClient client, Item item) {
		if (client.player == null) return 0;
		int total = 0;
		for (int i = 0; i < client.player.getInventory().size(); i++) {
			ItemStack stack = client.player.getInventory().getStack(i);
			if (stack.isOf(item)) total += stack.getCount();
		}
		return total;
	}

	public static int countWaterBottlesInPlayerInventory(MinecraftClient client) {
		if (client.player == null) return 0;
		int total = 0;
		for (int i = 0; i < client.player.getInventory().size(); i++) {
			ItemStack stack = client.player.getInventory().getStack(i);
			if (matchesBottle(stack, Items.POTION, Potions.WATER)) total += stack.getCount();
		}
		return total;
	}

	private static void moveFullStack(ClientPlayerInteractionManager interaction, int syncId,
	                                  int fromSlot, int toSlot, ClientPlayerEntity player) {
		clickSlot(interaction, syncId, fromSlot, 0, SlotActionType.PICKUP, player);
		clickSlot(interaction, syncId, toSlot, 0, SlotActionType.PICKUP, player);
	}

	private static void moveOneItem(ClientPlayerInteractionManager interaction, int syncId,
	                                int fromSlot, int toSlot, ClientPlayerEntity player) {
		clickSlot(interaction, syncId, fromSlot, 0, SlotActionType.PICKUP, player);
		clickSlot(interaction, syncId, toSlot, 1, SlotActionType.PICKUP, player);
		clickSlot(interaction, syncId, fromSlot, 0, SlotActionType.PICKUP, player);
	}

	private static void clickSlot(ClientPlayerInteractionManager interaction, int syncId,
	                              int slotId, int button, SlotActionType actionType,
	                              ClientPlayerEntity player) {
		interaction.clickSlot(syncId, slotId, button, actionType, player);
	}

	private static void sendMessage(MinecraftClient client, String text) {
		if (client.player != null) {
			client.player.sendMessage(Text.literal(text), false);
		}
	}
}
