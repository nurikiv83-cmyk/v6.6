package com.itzbroxxz.autobrewer;

import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * Sleek dark-slate floating AI HUD displaying live task status, 3D A* navigator
 * direction arrow + distance, waypoints, HP/Hunger watch, and chest index count.
 */
public class HudAndPathOverlay implements HudRenderCallback {

	@Override
	public void onHudRender(DrawContext context, RenderTickCounter tickCounter) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client == null || client.player == null || client.options.hudHidden) return;
		AutoBrewerConfig cfg = AutoBrewerClient.CONTROLLER.getConfig();
		if (!cfg.hudOverlayEnabled) return;

		boolean active = AutoBrewerClient.ORDER_EXECUTOR.isRunning()
				|| AutoBrewerClient.CONTROLLER.isEnabled()
				|| AutoBrewerClient.CHEST_SCANNER.isScanning()
				|| AutoBrewerClient.NAVIGATOR.isNavigating();

		// Keep HUD subtle when idle (only show compact badge if user enabled it)
		int x = 8;
		int y = 8;
		int w = active ? 176 : 132;
		int h = active ? 56 : 22;

		context.fill(x, y, x + w, y + h, 0xBB14171D);
		context.fill(x, y, x + w, y + 1, 0xFF5B9BD5);
		context.fill(x, y + h - 1, x + w, y + h, 0xFF2E3440);
		context.fill(x, y, x + 1, y + h, 0xFF2E3440);
		context.fill(x + w - 1, y, x + w, y + h, 0xFF2E3440);

		String title = active ? "§bBaseCore AI §f6.6 §a●" : "§7BaseCore AI §f6.6";
		context.drawTextWithShadow(client.textRenderer, Text.literal(title), x + 6, y + 6, 0xFFFFFFFF);

		if (!active) {
			String chests = "§8" + AutoBrewerClient.CHEST_INDEX.getChestCount() + " chests";
			context.drawTextWithShadow(client.textRenderer, Text.literal(chests),
					x + w - 6 - client.textRenderer.getWidth(chests), y + 6, 0xFFFFFFFF);
			return;
		}

		// Line 2: Active task
		String taskLine;
		if (AutoBrewerClient.CHEST_SCANNER.isScanning()) {
			taskLine = "§bScan: §f" + AutoBrewerClient.CHEST_SCANNER.getProgressText();
		} else if (AutoBrewerClient.ORDER_EXECUTOR.isRunning()) {
			taskLine = "§aOrder: §f" + AutoBrewerClient.ORDER_EXECUTOR.getStatus();
		} else if (AutoBrewerClient.CONTROLLER.isEnabled()) {
			taskLine = "§eBrew: §f" + AutoBrewerClient.CONTROLLER.getCurrentStatus();
		} else {
			taskLine = "§7Nav: §fWalking...";
		}
		if (taskLine.length() > 27) taskLine = taskLine.substring(0, 26) + "…";
		context.drawTextWithShadow(client.textRenderer, Text.literal(taskLine), x + 6, y + 18, 0xFFFFFFFF);

		// Line 3: Navigator target + live direction arrow + distance
		BlockPos target = AutoBrewerClient.NAVIGATOR.getTargetPos();
		String navLine;
		if (target != null) {
			Vec3d playerPos = client.player.getEntityPos();
			double dist = Math.sqrt(playerPos.squaredDistanceTo(Vec3d.ofCenter(target)));
			String arrow = getDirectionArrow(client.player.getYaw(), playerPos, Vec3d.ofCenter(target));
			int wp = AutoBrewerClient.NAVIGATOR.getRemainingWaypoints();
			navLine = "§f" + arrow + " §7" + String.format("%.1fm", dist) + (wp > 0 ? " §8(" + wp + " wp)" : "");
		} else {
			navLine = "§7Target: §8Standing";
		}
		context.drawTextWithShadow(client.textRenderer, Text.literal(navLine), x + 6, y + 30, 0xFFFFFFFF);

		// Line 4: Survival + Index summary
		int hp = Math.round(client.player.getHealth());
		int food = client.player.getHungerManager().getFoodLevel();
		String guard = AutoBrewerClient.SURVIVAL.getStatus();
		String guardColor = guard.equals("Safe") ? "§a" : (guard.equals("Eating") ? "§e" : "§c");
		String bottom = "§7HP:§f" + hp + " §7Food:§f" + food + " " + guardColor + guard;
		context.drawTextWithShadow(client.textRenderer, Text.literal(bottom), x + 6, y + 42, 0xFFFFFFFF);
	}

	private String getDirectionArrow(float yaw, Vec3d from, Vec3d to) {
		double dx = to.x - from.x;
		double dz = to.z - from.z;
		float targetYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
		float diff = MathHelper.wrapDegrees(targetYaw - yaw);

		if (diff >= -22.5f && diff < 22.5f) return "↑";
		if (diff >= 22.5f && diff < 67.5f) return "↗";
		if (diff >= 67.5f && diff < 112.5f) return "→";
		if (diff >= 112.5f && diff < 157.5f) return "↘";
		if (diff >= -67.5f && diff < -22.5f) return "↖";
		if (diff >= -112.5f && diff < -67.5f) return "←";
		if (diff >= -157.5f && diff < -112.5f) return "↙";
		return "↓";
	}
}
