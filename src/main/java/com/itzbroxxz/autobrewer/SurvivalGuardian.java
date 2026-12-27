package com.itzbroxxz.autobrewer;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;

/**
 * Smart survival guardian:
 * - Auto-eats food from hotbar when hunger drops below threshold.
 * - Watches HP for danger; stops active automation, sends webhook alert,
 *   and navigates back to the saved Safe Point if configured.
 */
public class SurvivalGuardian {
	private boolean eating = false;
	private int savedSlot = -1;
	private int eatTicks = 0;
	private int alertCooldown = 0;
	private String status = "Safe";

	public String getStatus() {
		return status;
	}

	public boolean isEating() {
		return eating;
	}

	public void tick(MinecraftClient client) {
		if (client.player == null || client.world == null) {
			stopEating(client);
			return;
		}
		if (alertCooldown > 0) alertCooldown--;

		AutoBrewerConfig cfg = AutoBrewerClient.CONTROLLER.getConfig();
		ClientPlayerEntity player = client.player;

		// 1. Critical HP check -> alert + retreat to Safe Point
		float hp = player.getHealth();
		if (cfg.survivalGuardEnabled && hp <= cfg.criticalHpThreshold && alertCooldown == 0) {
			alertCooldown = 200; // 10s cooldown
			status = "LOW HP!";
			stopEating(client);

			if (AutoBrewerClient.ORDER_EXECUTOR.isRunning()) {
				AutoBrewerClient.ORDER_EXECUTOR.stop(client, "§c[Survival] Critical HP (" + Math.round(hp) + ")! Paused order.", true);
			}
			if (AutoBrewerClient.CHEST_SCANNER.isScanning()) {
				AutoBrewerClient.CHEST_SCANNER.stop(client, "§c[Survival] Critical HP! Stopped chest scan.");
			}
			AutoBrewerClient.CONTROLLER.playAlertSound(client, SoundEvents.ENTITY_WITHER_SPAWN);
			AutoBrewerClient.WEBHOOK.sendAlert(cfg, "Critical HP Alert",
					"Player " + AutoBrewerController.getAccountName(client) + " dropped to " + Math.round(hp) + " HP!");

			if (cfg.safePoint != null && !AutoBrewerClient.NAVIGATOR.isNavigating()) {
				AutoBrewerClient.NAVIGATOR.navigateTo(client, cfg.safePoint.toBlockPos(), cfg.useBaritone);
				player.sendMessage(Text.literal("§e[Survival] Retreating to Safe Point..."), false);
				status = "Retreating";
			}
			return;
		}

		// 2. Auto-eat when hungry and no screen is open
		if (cfg.autoEatEnabled && client.currentScreen == null) {
			int foodLevel = player.getHungerManager().getFoodLevel();
			if (eating) {
				eatTicks++;
				if (foodLevel >= 19 || eatTicks > 45 || !isFood(player.getMainHandStack())) {
					stopEating(client);
					status = "Safe";
				} else {
					client.options.useKey.setPressed(true);
				}
				return;
			}

			if (foodLevel <= cfg.autoEatThreshold) {
				int foodSlot = findFoodInHotbar(player);
				if (foodSlot >= 0) {
					savedSlot = player.getInventory().getSelectedSlot();
					player.getInventory().setSelectedSlot(foodSlot);
					eating = true;
					eatTicks = 0;
					status = "Eating";
					client.options.useKey.setPressed(true);
				} else {
					status = "No Food";
				}
				return;
			}
		} else if (eating) {
			stopEating(client);
		}

		if (alertCooldown < 120) {
			status = "Safe";
		}
	}

	private void stopEating(MinecraftClient client) {
		if (eating) {
			if (client != null && client.options != null) {
				client.options.useKey.setPressed(false);
			}
			if (client != null && client.player != null && savedSlot >= 0 && savedSlot < 9) {
				client.player.getInventory().setSelectedSlot(savedSlot);
			}
			eating = false;
			savedSlot = -1;
			eatTicks = 0;
		}
	}

	private int findFoodInHotbar(ClientPlayerEntity player) {
		for (int i = 0; i < 9; i++) {
			if (isFood(player.getInventory().getStack(i))) {
				return i;
			}
		}
		return -1;
	}

	private boolean isFood(ItemStack stack) {
		return stack != null && !stack.isEmpty() && stack.contains(DataComponentTypes.FOOD);
	}
}
