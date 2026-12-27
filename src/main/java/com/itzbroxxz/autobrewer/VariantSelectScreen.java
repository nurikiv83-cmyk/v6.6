package com.itzbroxxz.autobrewer;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.item.Item;
import net.minecraft.text.Text;

import java.util.List;

public class VariantSelectScreen extends Screen {
	private static final int[] BATCH_OPTIONS = {0, 3, 6, 9, 12, 18, 27};

	private final Screen hubScreen;
	private final Screen brewingScreen;
	private final PotionRecipeRegistry.PotionDef potion;

	private PotionRecipeRegistry.Form selectedForm;
	private PotionRecipeRegistry.Modifier selectedModifier;
	private int selectedBatchIndex = 0;

	public VariantSelectScreen(Screen hubScreen, Screen brewingScreen, PotionRecipeRegistry.PotionDef potion) {
		super(Text.literal(potion.displayName()));
		this.hubScreen = hubScreen;
		this.brewingScreen = brewingScreen;
		this.potion = potion;

		AutoBrewerConfig cfg = AutoBrewerClient.CONTROLLER.getConfig();
		this.selectedForm = cfg.form;
		this.selectedModifier = potion.clampModifier(cfg.modifier);
		for (int i = 0; i < BATCH_OPTIONS.length; i++) {
			if (BATCH_OPTIONS[i] == cfg.targetCount) {
				this.selectedBatchIndex = i;
				break;
			}
		}
	}

	@Override
	protected void init() {
		super.init();
		this.clearChildren();

		int panelW = Math.min(360, this.width - 24);
		int panelX = (this.width - panelW) / 2;
		int topY = Math.max(24, (this.height - 226) / 2);

		int btnW = (panelW - 24 - 8) / 3;
		int formY = topY + 38;
		for (int i = 0; i < PotionRecipeRegistry.Form.values().length; i++) {
			PotionRecipeRegistry.Form form = PotionRecipeRegistry.Form.values()[i];
			boolean active = selectedForm == form;
			String label = (active ? "§f▸ " : "§7") + form.label;
			this.addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> {
				selectedForm = form;
				init();
			}).dimensions(panelX + 12 + i * (btnW + 4), formY, btnW, 19).build());
		}

		int modY = formY + 32;
		for (int i = 0; i < PotionRecipeRegistry.Modifier.values().length; i++) {
			PotionRecipeRegistry.Modifier mod = PotionRecipeRegistry.Modifier.values()[i];
			boolean supported = mod == PotionRecipeRegistry.Modifier.BASE
					|| (mod == PotionRecipeRegistry.Modifier.EXTENDED && potion.supportsExtended())
					|| (mod == PotionRecipeRegistry.Modifier.STRONG && potion.supportsStrong());
			boolean active = selectedModifier == mod;
			String label = !supported ? "§8" + mod.label : (active ? "§f▸ " : "§7") + mod.label;
			ButtonWidget btn = ButtonWidget.builder(Text.literal(label), b -> {
				selectedModifier = mod;
				init();
			}).dimensions(panelX + 12 + i * (btnW + 4), modY, btnW, 19).build();
			btn.active = supported;
			this.addDrawableChild(btn);
		}

		int batchY = modY + 32;
		int batchVal = BATCH_OPTIONS[selectedBatchIndex];
		String batchText = batchVal == 0 ? "§fBatch: §7Unlimited" : "§fBatch: §7" + batchVal + " bottles";
		this.addDrawableChild(ButtonWidget.builder(Text.literal(batchText), b -> {
			selectedBatchIndex = (selectedBatchIndex + 1) % BATCH_OPTIONS.length;
			init();
		}).dimensions(panelX + 12, batchY, panelW - 24, 19).build());

		int actionY = topY + 196;
		int backW = 62;
		int queueW = 92;
		int startW = panelW - 24 - backW - queueW - 8;

		this.addDrawableChild(ButtonWidget.builder(Text.literal("Back"), b -> {
			if (this.client != null) {
				this.client.setScreen(hubScreen);
			}
		}).dimensions(panelX + 12, actionY, backW, 19).build());

		this.addDrawableChild(ButtonWidget.builder(Text.literal("+ Add Queue"), b -> {
			AutoBrewerClient.CONTROLLER.addToQueue(new PotionRecipeRegistry.QueueEntryData(
					potion.id(), selectedForm, selectedModifier, BATCH_OPTIONS[selectedBatchIndex]
			));
			if (this.client != null) {
				this.client.setScreen(new AutoBrewerScreen(brewingScreen, AutoBrewerScreen.Tab.QUEUE));
			}
		}).dimensions(panelX + 12 + backW + 4, actionY, queueW, 19).build());

		this.addDrawableChild(ButtonWidget.builder(Text.literal("§aStart Now"), b -> {
			if (this.client != null) {
				AutoBrewerClient.CONTROLLER.setSelection(
						potion.id(), selectedForm, selectedModifier, BATCH_OPTIONS[selectedBatchIndex]
				);
				AutoBrewerClient.CONTROLLER.start(this.client);
				this.client.setScreen(brewingScreen);
			}
		}).dimensions(panelX + 12 + backW + queueW + 8, actionY, startW, 19).build());
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		int panelW = Math.min(360, this.width - 24);
		int panelX = (this.width - panelW) / 2;
		int topY = Math.max(24, (this.height - 226) / 2);
		int bottomY = topY + 224;

		context.fill(panelX, topY, panelX + panelW, bottomY, 0xE6181A1F);
		context.fill(panelX, topY, panelX + panelW, topY + 1, 0xFF3A4150);
		context.fill(panelX, bottomY - 1, panelX + panelW, bottomY, 0xFF3A4150);
		context.fill(panelX, topY, panelX + 1, bottomY, 0xFF3A4150);
		context.fill(panelX + panelW - 1, topY, panelX + panelW, bottomY, 0xFF3A4150);

		super.render(context, mouseX, mouseY, delta);

		context.drawCenteredTextWithShadow(
				this.textRenderer,
				Text.literal("§f" + potion.displayName() + " §7— Configure"),
				this.width / 2,
				topY + 10,
				0xFFFFFFFF
		);
		context.drawTextWithShadow(this.textRenderer, Text.literal("§7Form"), panelX + 12, topY + 27, 0xFFFFFFFF);
		context.drawTextWithShadow(this.textRenderer, Text.literal("§7Variant"), panelX + 12, topY + 59, 0xFFFFFFFF);

		int checkY = topY + 128;
		context.drawTextWithShadow(this.textRenderer, Text.literal("§7Ingredients"), panelX + 12, checkY, 0xFFFFFFFF);
		checkY += 11;

		int waterCount = this.client != null ? AutoBrewerController.countWaterBottlesInPlayerInventory(this.client) : 0;
		context.drawTextWithShadow(
				this.textRenderer,
				Text.literal((waterCount > 0 ? "§a• " : "§c• ") + "Water Bottle §7(" + waterCount + ")"),
				panelX + 12, checkY, 0xFFFFFFFF
		);
		checkY += 10;

		List<Item> req = potion.getRequiredIngredients(selectedModifier, selectedForm);
		StringBuilder row = new StringBuilder();
		int shown = 0;
		for (int i = 0; i < req.size(); i++) {
			Item item = req.get(i);
			int count = this.client != null ? AutoBrewerController.countItemInPlayerInventory(this.client, item) : 0;
			if (row.length() > 0) row.append("  ");
			row.append(count > 0 ? "§a• " : "§c• ").append(PotionRecipeRegistry.getItemDisplayName(item)).append(" §7(").append(count).append(")");
			shown++;
			if (shown == 2 || i == req.size() - 1) {
				context.drawTextWithShadow(this.textRenderer, Text.literal(row.toString()), panelX + 12, checkY, 0xFFFFFFFF);
				row.setLength(0);
				shown = 0;
				checkY += 10;
			}
		}
	}

	@Override
	public boolean shouldPause() {
		return false;
	}
}
