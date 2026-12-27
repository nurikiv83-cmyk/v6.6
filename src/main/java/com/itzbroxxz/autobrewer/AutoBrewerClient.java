package com.itzbroxxz.autobrewer;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.BrewingStandScreen;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.option.KeyBinding;
import org.lwjgl.glfw.GLFW;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.BlockPos;

public class AutoBrewerClient implements ClientModInitializer {
	public static final AutoBrewerController CONTROLLER = new AutoBrewerController();
	public static final BaseChestIndex CHEST_INDEX = new BaseChestIndex();
	public static final BaseNavigator NAVIGATOR = new BaseNavigator();
	public static final OrderExecutor ORDER_EXECUTOR = new OrderExecutor();
	public static final GeminiChatResponder GEMINI = new GeminiChatResponder();
	public static final BaseChestScanner CHEST_SCANNER = new BaseChestScanner();
	public static final SurvivalGuardian SURVIVAL = new SurvivalGuardian();
	public static final WebhookNotifier WEBHOOK = new WebhookNotifier();

	private static BlockPos lastOpenedContainerPos = null;
	private static KeyBinding openHubKey;
	private static KeyBinding toggleHudKey;
	private static KeyBinding panicStopKey;

	public static void setLastOpenedContainerPos(BlockPos pos) {
		lastOpenedContainerPos = pos;
	}

	@Override
	public void onInitializeClient() {
		CHEST_INDEX.load();
		openHubKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.autobrewer.open_hub",
				GLFW.GLFW_KEY_B,
				KeyBinding.Category.MISC
		));
		toggleHudKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.autobrewer.toggle_hud",
				GLFW.GLFW_KEY_H,
				KeyBinding.Category.MISC
		));
		panicStopKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.autobrewer.panic_stop",
				GLFW.GLFW_KEY_N,
				KeyBinding.Category.MISC
		));
		GEMINI.register();
		HudRenderCallback.EVENT.register(new HudAndPathOverlay());

		UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
			if (world.isClient()) {
				BlockPos pos = hitResult.getBlockPos();
				boolean isContainer = world.getBlockState(pos).isOf(Blocks.CHEST)
						|| world.getBlockState(pos).isOf(Blocks.TRAPPED_CHEST)
						|| world.getBlockState(pos).isOf(Blocks.BARREL)
						|| world.getBlockState(pos).getBlock().getTranslationKey().contains("shulker_box");
				if (isContainer) {
					lastOpenedContainerPos = pos;
				}
				boolean consumed = CONTROLLER.handleBlockLink(MinecraftClient.getInstance(), pos);
				if (consumed) {
					return ActionResult.SUCCESS;
				}
			}
			return ActionResult.PASS;
		});

		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (screen instanceof BrewingStandScreen) {
				int x = (scaledWidth / 2) + 92;
				int y = (scaledHeight / 2) - 70;

				ButtonWidget toggleButton = ButtonWidget.builder(getToggleLabel(), btn -> {
					CONTROLLER.toggle(client);
					btn.setMessage(getToggleLabel());
				}).dimensions(x, y, 102, 19).build();

				ButtonWidget hubButton = ButtonWidget.builder(Text.literal("Open Hub"), btn -> {
					client.setScreen(new AutoBrewerScreen(screen));
				}).dimensions(x, y + 23, 102, 19).build();

				Screens.getButtons(screen).add(toggleButton);
				Screens.getButtons(screen).add(hubButton);

				ScreenEvents.afterTick(screen).register(ticked -> toggleButton.setMessage(getToggleLabel()));

				ScreenEvents.afterRender(screen).register((rendered, context, mouseX, mouseY, tickDelta) -> {
					int panelX = x;
					int panelY = y + 46;
					int panelW = 132;
					int panelH = 44;

					context.fill(panelX, panelY, panelX + panelW, panelY + panelH, 0xCC181A1F);
					context.fill(panelX, panelY, panelX + panelW, panelY + 1, 0xFF3A4150);
					context.fill(panelX, panelY + panelH - 1, panelX + panelW, panelY + panelH, 0xFF3A4150);

					String selected = CONTROLLER.getSelectedSummary();
					if (selected.length() > 21) selected = selected.substring(0, 20) + "…";
					int limit = CONTROLLER.getConfig().targetCount;
					String countText = limit > 0
							? "Brewed: " + CONTROLLER.getBrewedCount() + " / " + limit
							: "Brewed: " + CONTROLLER.getBrewedCount() + " / ∞";

					context.drawTextWithShadow(client.textRenderer, Text.literal("§f" + selected), panelX + 6, panelY + 6, 0xFFFFFFFF);
					context.drawTextWithShadow(client.textRenderer, Text.literal("§7" + CONTROLLER.getCurrentStatus()), panelX + 6, panelY + 18, 0xFFFFFFFF);
					context.drawTextWithShadow(client.textRenderer, Text.literal("§7" + countText), panelX + 6, panelY + 30, 0xFFFFFFFF);
				});
			}

			// Auto-index EVERY chest, barrel, or shulker box opened across the entire base
			if (screen instanceof GenericContainerScreen containerScreen && lastOpenedContainerPos != null) {
				final BlockPos posCopy = lastOpenedContainerPos;
				ScreenEvents.remove(screen).register(removed -> {
					CHEST_INDEX.recordContainer(posCopy, containerScreen.getScreenHandler());
				});
			}
		});

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (openHubKey != null && openHubKey.wasPressed()) {
				if (client.currentScreen == null) {
					client.setScreen(new AutoBrewerScreen(null));
				}
			}
			while (toggleHudKey != null && toggleHudKey.wasPressed()) {
				AutoBrewerConfig cfg = CONTROLLER.getConfig();
				cfg.hudOverlayEnabled = !cfg.hudOverlayEnabled;
				cfg.save();
				if (client.player != null) {
					client.player.sendMessage(Text.literal("§b[BaseCore AI] §fHUD overlay " + (cfg.hudOverlayEnabled ? "§aON" : "§7OFF")), true);
				}
			}
			while (panicStopKey != null && panicStopKey.wasPressed()) {
				NAVIGATOR.stop(client);
				if (CHEST_SCANNER.isScanning()) CHEST_SCANNER.stop(client, "§c[BaseCore AI] Scan stopped.");
				if (ORDER_EXECUTOR.isRunning()) ORDER_EXECUTOR.stop(client, "§c[BaseCore AI] Order stopped.", false);
				if (CONTROLLER.isEnabled()) CONTROLLER.stop(client, "§c[BaseCore AI] AutoBrew stopped.", false, false);
				if (client.player != null) {
					client.player.sendMessage(Text.literal("§c[BaseCore AI] Panic Stop: all tasks halted."), true);
				}
			}
			SURVIVAL.tick(client);
			CHEST_SCANNER.tick(client);
			ORDER_EXECUTOR.tick(client);
			CONTROLLER.tick(client);
		});
	}

	private static Text getToggleLabel() {
		return CONTROLLER.isEnabled()
				? Text.literal("§aAutoBrew: ON")
				: Text.literal("§7AutoBrew: OFF");
	}
}
