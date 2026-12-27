package com.itzbroxxz.autobrewer;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Autonomous base chest scanner:
 * Walks to every nearby Chest, Trapped Chest, Barrel, and Shulker Box (20x8x20),
 * opens it, lets BaseChestIndex record all items & Enchanted Books, closes it,
 * and continues until the entire storage room is indexed.
 */
public class BaseChestScanner {
	private enum Phase {
		IDLE,
		WALKING,
		WAITING_OPEN,
		WAITING_CLOSE
	}

	private final List<BlockPos> queue = new ArrayList<>();
	private Phase phase = Phase.IDLE;
	private BlockPos currentTarget = null;
	private int totalFound = 0;
	private int scannedCount = 0;
	private int timer = 0;

	public boolean isScanning() {
		return phase != Phase.IDLE;
	}

	public String getProgressText() {
		if (!isScanning()) return "Idle";
		return scannedCount + "/" + totalFound;
	}

	public void startScan(MinecraftClient client) {
		if (client.player == null || client.world == null) return;
		if (AutoBrewerClient.ORDER_EXECUTOR.isRunning()) {
			client.player.sendMessage(Text.literal("§e[Base Scan] Stop the active order before scanning."), false);
			return;
		}

		queue.clear();
		BlockPos origin = client.player.getBlockPos();
		for (int dx = -10; dx <= 10; dx++) {
			for (int dy = -4; dy <= 4; dy++) {
				for (int dz = -10; dz <= 10; dz++) {
					BlockPos pos = origin.add(dx, dy, dz);
					BlockState state = client.world.getBlockState(pos);
					if (isContainer(state)) {
						queue.add(pos);
					}
				}
			}
		}

		queue.sort(Comparator.comparingDouble(p -> p.getSquaredDistance(origin)));
		totalFound = queue.size();
		scannedCount = 0;

		if (queue.isEmpty()) {
			client.player.sendMessage(Text.literal("§e[Base Scan] No chests, barrels, or shulkers found within 20x8x20."), false);
			return;
		}

		client.player.sendMessage(Text.literal("§b[Base Scan] Found " + totalFound + " containers. Starting autonomous scan..."), false);
		nextTarget(client);
	}

	public void stop(MinecraftClient client, String message) {
		phase = Phase.IDLE;
		queue.clear();
		currentTarget = null;
		timer = 0;
		AutoBrewerClient.NAVIGATOR.stop(client);
		if (message != null && !message.isEmpty() && client.player != null) {
			client.player.sendMessage(Text.literal(message), false);
		}
	}

	public void tick(MinecraftClient client) {
		if (phase == Phase.IDLE || client.player == null || client.world == null || client.interactionManager == null) {
			return;
		}

		switch (phase) {
			case WALKING -> {
				if (currentTarget == null) {
					nextTarget(client);
					return;
				}
				if (client.player.squaredDistanceTo(Vec3d.ofCenter(currentTarget)) <= 4.2 * 4.2) {
					AutoBrewerClient.NAVIGATOR.stop(client);
					AutoBrewerClient.setLastOpenedContainerPos(currentTarget);
					BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(currentTarget), Direction.UP, currentTarget, false);
					client.interactionManager.interactBlock(client.player, Hand.MAIN_HAND, hit);
					phase = Phase.WAITING_OPEN;
					timer = 0;
					return;
				}
				boolean done = AutoBrewerClient.NAVIGATOR.tick(client);
				if (done && client.player.squaredDistanceTo(Vec3d.ofCenter(currentTarget)) > 4.2 * 4.2) {
					// Could not reach this container; skip it gracefully
					scannedCount++;
					nextTarget(client);
				}
			}
			case WAITING_OPEN -> {
				timer++;
				if (client.currentScreen instanceof GenericContainerScreen) {
					phase = Phase.WAITING_CLOSE;
					timer = 0;
				} else if (timer > 30) {
					// Container blocked or out of reach; skip
					scannedCount++;
					nextTarget(client);
				}
			}
			case WAITING_CLOSE -> {
				timer++;
				if (timer >= 6) {
					if (client.currentScreen instanceof GenericContainerScreen) {
						client.player.closeHandledScreen();
					}
					scannedCount++;
					nextTarget(client);
				}
			}
			default -> {
			}
		}
	}

	private void nextTarget(MinecraftClient client) {
		if (queue.isEmpty()) {
			int indexed = AutoBrewerClient.CHEST_INDEX.getChestCount();
			stop(client, "§a[Base Scan] Complete! Indexed " + scannedCount + " containers (" + indexed + " total in memory).");
			AutoBrewerClient.WEBHOOK.sendAlert(AutoBrewerClient.CONTROLLER.getConfig(),
					"Base Scan Complete", "Scanned " + scannedCount + " containers. Total indexed: " + indexed);
			return;
		}
		currentTarget = queue.remove(0);
		phase = Phase.WALKING;
		timer = 0;
		AutoBrewerClient.NAVIGATOR.navigateTo(client, currentTarget, AutoBrewerClient.CONTROLLER.getConfig().useBaritone);
	}

	private boolean isContainer(BlockState state) {
		return state.isOf(Blocks.CHEST)
				|| state.isOf(Blocks.TRAPPED_CHEST)
				|| state.isOf(Blocks.BARREL)
				|| state.getBlock().getTranslationKey().contains("shulker_box");
	}
}
