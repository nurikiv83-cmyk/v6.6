package com.itzbroxxz.autobrewer;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public class AutoBrewerScreen extends Screen {
	public enum Tab {
		ORDER("Order"),
		POTIONS("Potions"),
		STORAGE("Storage"),
		QUEUE("Queue"),
		KITS("Kits"),
		GUARD("Guard"),
		SETUP("Setup");

		public final String label;

		Tab(String label) {
			this.label = label;
		}
	}

	private static final int[] SPEED_PRESETS = {4, 6, 8, 12};
	private static final String[] SPEED_NAMES = {"Fast (4t)", "Normal (6t)", "Safe (8t)", "Strict (12t)"};

	private final Screen parent;
	private Tab activeTab;
	private String searchQuery = "";
	private String storageFilter = "";
	private TextFieldWidget searchField;
	private TextFieldWidget storageField;
	private TextFieldWidget orderInput;
	private TextFieldWidget apiKeyField;
	private TextFieldWidget discordField;
	private TextFieldWidget tgTokenField;
	private TextFieldWidget tgChatField;
	private final List<PotionButtonEntry> potionButtons = new ArrayList<>();

	private record PotionButtonEntry(ButtonWidget button, PotionRecipeRegistry.PotionDef potion) {
	}

	public AutoBrewerScreen(Screen parent) {
		this(parent, Tab.ORDER);
	}

	public AutoBrewerScreen(Screen parent, Tab initialTab) {
		super(Text.literal("BaseCore AI v6.6"));
		this.parent = parent;
		this.activeTab = initialTab;
	}

	@Override
	protected void init() {
		super.init();
		this.clearChildren();
		potionButtons.clear();
		searchField = null;
		storageField = null;
		orderInput = null;
		apiKeyField = null;
		discordField = null;
		tgTokenField = null;
		tgChatField = null;

		int panelW = Math.min(520, this.width - 14);
		int panelX = (this.width - panelW) / 2;
		int panelTop = 14;
		int panelBottom = this.height - 12;

		Tab[] tabs = Tab.values();
		int tabW = (panelW - 24 - (tabs.length - 1) * 3) / tabs.length;
		for (int i = 0; i < tabs.length; i++) {
			Tab t = tabs[i];
			String label = (t == activeTab ? "§f" : "§7") + t.label;
			if (t == Tab.QUEUE && !AutoBrewerClient.CONTROLLER.getConfig().queue.isEmpty()) {
				label += " (" + AutoBrewerClient.CONTROLLER.getConfig().queue.size() + ")";
			}
			this.addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> {
				activeTab = t;
				init();
			}).dimensions(panelX + 12 + i * (tabW + 3), panelTop + 24, tabW, 17).build());
		}

		// Footer buttons
		this.addDrawableChild(ButtonWidget.builder(Text.literal("Close"), b -> {
			if (this.client != null) this.client.setScreen(parent);
		}).dimensions(panelX + panelW - 72, panelBottom - 24, 60, 18).build());

		this.addDrawableChild(ButtonWidget.builder(getFooterToggleLabel(), b -> {
			if (this.client != null) {
				if (AutoBrewerClient.CHEST_SCANNER.isScanning()) {
					AutoBrewerClient.CHEST_SCANNER.stop(this.client, "§c[Base Scan] Stopped.");
				} else if (AutoBrewerClient.ORDER_EXECUTOR.isRunning()) {
					AutoBrewerClient.ORDER_EXECUTOR.stop(this.client, "§c[Order AI] Stopped.", false);
				} else {
					AutoBrewerClient.CONTROLLER.toggle(this.client);
				}
				b.setMessage(getFooterToggleLabel());
			}
		}).dimensions(panelX + 12, panelBottom - 24, 114, 18).build());

		int contentTop = panelTop + 48;
		int contentBottom = panelBottom - 30;

		switch (activeTab) {
			case ORDER -> initOrderTab(panelX, panelW, contentTop, contentBottom);
			case POTIONS -> initPotionsTab(panelX, panelW, contentTop, contentBottom);
			case STORAGE -> initStorageTab(panelX, panelW, contentTop);
			case QUEUE -> initQueueTab(panelX, panelW, contentTop, contentBottom);
			case KITS -> initKitsTab(panelX, panelW, contentTop);
			case GUARD -> initGuardTab(panelX, panelW, contentTop);
			case SETUP -> initSetupTab(panelX, panelW, contentTop);
		}
	}

	private void initOrderTab(int panelX, int panelW, int contentTop, int contentBottom) {
		AutoBrewerConfig cfg = AutoBrewerClient.CONTROLLER.getConfig();
		int presetY = contentBottom - 44;

		// Quick Custom Order Presets row (up to 3 shown + Save button)
		int saveW = 54;
		int shown = Math.min(3, cfg.customOrders.size());
		int availW = panelW - 24 - saveW - 4;
		int chipW = shown > 0 ? Math.max(60, (availW - (shown - 1) * 4) / shown) : 80;
		for (int i = 0; i < shown; i++) {
			AutoBrewerConfig.CustomOrderPreset preset = cfg.customOrders.get(i);
			String label = preset.name();
			if (label.length() > 18) label = label.substring(0, 17) + "…";
			this.addDrawableChild(ButtonWidget.builder(Text.literal("§7" + label), b -> {
				if (this.client != null) {
					AutoBrewerClient.ORDER_EXECUTOR.submitNaturalOrder(this.client, preset.prompt());
				}
			}).dimensions(panelX + 12 + i * (chipW + 4), presetY, chipW, 17).build());
		}

		this.addDrawableChild(ButtonWidget.builder(Text.literal("§a+ Save"), b -> {
			if (orderInput != null) {
				String text = orderInput.getText().trim();
				if (!text.isEmpty()) {
					String name = text.length() > 20 ? text.substring(0, 19) + "…" : text;
					cfg.customOrders.add(0, new AutoBrewerConfig.CustomOrderPreset(name, text));
					if (cfg.customOrders.size() > 6) cfg.customOrders.remove(cfg.customOrders.size() - 1);
					cfg.save();
					init();
				}
			}
		}).dimensions(panelX + panelW - 12 - saveW, presetY, saveW, 17).build());

		int inputY = contentBottom - 22;
		orderInput = new TextFieldWidget(
				this.textRenderer,
				panelX + 12,
				inputY,
				panelW - 24 - 66,
				18,
				Text.literal("Order")
		);
		orderInput.setMaxLength(200);
		orderInput.setPlaceholder(Text.literal("Order anything (max netherite helmet, smelt iron, 6 splash strength)..."));
		this.addDrawableChild(orderInput);

		this.addDrawableChild(ButtonWidget.builder(Text.literal("§bSend"), b -> {
			if (this.client != null && orderInput != null) {
				String text = orderInput.getText().trim();
				if (!text.isEmpty()) {
					AutoBrewerClient.ORDER_EXECUTOR.submitNaturalOrder(this.client, text);
					orderInput.setText("");
				}
			}
		}).dimensions(panelX + panelW - 12 - 60, inputY, 60, 18).build());
	}

	private void initPotionsTab(int panelX, int panelW, int contentTop, int contentBottom) {
		searchField = new TextFieldWidget(
				this.textRenderer, panelX + 12, contentTop, panelW - 24, 18, Text.literal("Search")
		);
		searchField.setPlaceholder(Text.literal("Search potions..."));
		searchField.setText(searchQuery);
		searchField.setChangedListener(text -> {
			searchQuery = text;
			rebuildPotionGrid(panelX, panelW, contentTop + 23, contentBottom);
		});
		this.addDrawableChild(searchField);
		rebuildPotionGrid(panelX, panelW, contentTop + 23, contentBottom);
	}

	private void rebuildPotionGrid(int panelX, int panelW, int startY, int contentBottom) {
		for (PotionButtonEntry entry : potionButtons) {
			this.remove(entry.button());
		}
		potionButtons.clear();

		String query = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
		List<PotionRecipeRegistry.PotionDef> filtered = new ArrayList<>();
		for (PotionRecipeRegistry.PotionDef def : PotionRecipeRegistry.ALL_POTIONS) {
			if (query.isEmpty() || def.displayName().toLowerCase(Locale.ROOT).contains(query)) {
				filtered.add(def);
			}
		}

		int cols = 3;
		int gapX = 5;
		int gapY = 4;
		int btnW = (panelW - 24 - gapX * (cols - 1)) / cols;
		int btnH = 19;

		for (int i = 0; i < filtered.size(); i++) {
			PotionRecipeRegistry.PotionDef def = filtered.get(i);
			int col = i % cols;
			int row = i / cols;
			int x = panelX + 12 + col * (btnW + gapX);
			int y = startY + row * (btnH + gapY);
			if (y + btnH > contentBottom) break;

			boolean hasAll = hasBaseIngredients(def);
			String dot = hasAll ? "§a• " : "§c• ";
			ButtonWidget btn = ButtonWidget.builder(Text.literal(dot + "§f" + def.displayName()), b -> {
				if (this.client != null) {
					this.client.setScreen(new VariantSelectScreen(this, parent, def));
				}
			}).dimensions(x, y, btnW, btnH).build();

			this.addDrawableChild(btn);
			potionButtons.add(new PotionButtonEntry(btn, def));
		}
	}

	private void initStorageTab(int panelX, int panelW, int contentTop) {
		int rightBtns = 136;
		storageField = new TextFieldWidget(
				this.textRenderer, panelX + 12, contentTop, panelW - 24 - rightBtns, 18, Text.literal("Search Base")
		);
		storageField.setPlaceholder(Text.literal("Search indexed base chests..."));
		storageField.setText(storageFilter);
		storageField.setChangedListener(text -> storageFilter = text);
		this.addDrawableChild(storageField);

		boolean scanning = AutoBrewerClient.CHEST_SCANNER.isScanning();
		this.addDrawableChild(ButtonWidget.builder(
				Text.literal(scanning ? "§cStop Scan" : "§bScan All"),
				b -> {
					if (this.client != null) {
						if (scanning) {
							AutoBrewerClient.CHEST_SCANNER.stop(this.client, "§c[Base Scan] Cancelled.");
						} else {
							AutoBrewerClient.CHEST_SCANNER.startScan(this.client);
							this.client.setScreen(null);
						}
					}
				}
		).dimensions(panelX + panelW - 12 - 130, contentTop, 68, 18).build());

		this.addDrawableChild(ButtonWidget.builder(Text.literal("Clear"), b -> {
			AutoBrewerClient.CHEST_INDEX.clear();
		}).dimensions(panelX + panelW - 12 - 58, contentTop, 58, 18).build());
	}

	private void initQueueTab(int panelX, int panelW, int contentTop, int contentBottom) {
		AutoBrewerController ctrl = AutoBrewerClient.CONTROLLER;
		List<PotionRecipeRegistry.QueueEntryData> queue = ctrl.getConfig().queue;
		int y = contentTop + 4;
		int maxVisible = Math.max(1, (contentBottom - y - 28) / 22);
		for (int i = 0; i < Math.min(queue.size(), maxVisible); i++) {
			int idx = i;
			this.addDrawableChild(ButtonWidget.builder(Text.literal("§c×"), b -> {
				ctrl.removeFromQueue(idx);
				init();
			}).dimensions(panelX + panelW - 34, y, 22, 18).build());
			y += 22;
		}
		int actionY = contentBottom - 22;
		this.addDrawableChild(ButtonWidget.builder(Text.literal("§fStart Queue"), b -> {
			if (this.client != null) {
				ctrl.startQueue(this.client);
				this.client.setScreen(parent);
			}
		}).dimensions(panelX + 12, actionY, 96, 18).build());
		this.addDrawableChild(ButtonWidget.builder(Text.literal("Clear Queue"), b -> {
			ctrl.clearQueue();
			init();
		}).dimensions(panelX + 114, actionY, 90, 18).build());
	}

	private void initKitsTab(int panelX, int panelW, int contentTop) {
		int y = contentTop + 4;
		for (PotionRecipeRegistry.KitPreset kit : PotionRecipeRegistry.KIT_PRESETS) {
			this.addDrawableChild(ButtonWidget.builder(Text.literal("Load & Start"), b -> {
				if (this.client != null) {
					AutoBrewerClient.CONTROLLER.loadKitAndStart(this.client, kit);
					this.client.setScreen(parent);
				}
			}).dimensions(panelX + panelW - 102, y + 6, 90, 18).build());
			y += 37;
		}
	}

	private void initGuardTab(int panelX, int panelW, int contentTop) {
		AutoBrewerConfig cfg = AutoBrewerClient.CONTROLLER.getConfig();
		int halfW = (panelW - 24 - 6) / 2;
		int y = contentTop + 4;

		this.addDrawableChild(ButtonWidget.builder(Text.literal("HUD Overlay: " + (cfg.hudOverlayEnabled ? "§aON" : "§7OFF")), b -> {
			cfg.hudOverlayEnabled = !cfg.hudOverlayEnabled;
			cfg.save();
			init();
		}).dimensions(panelX + 12, y, halfW, 18).build());

		this.addDrawableChild(ButtonWidget.builder(Text.literal("Auto-Eat: " + (cfg.autoEatEnabled ? "§aON" : "§7OFF")), b -> {
			cfg.autoEatEnabled = !cfg.autoEatEnabled;
			cfg.save();
			init();
		}).dimensions(panelX + 12 + halfW + 6, y, halfW, 18).build());

		y += 22;
		this.addDrawableChild(ButtonWidget.builder(Text.literal("HP Guard: " + (cfg.survivalGuardEnabled ? "§aON" : "§7OFF")), b -> {
			cfg.survivalGuardEnabled = !cfg.survivalGuardEnabled;
			cfg.save();
			init();
		}).dimensions(panelX + 12, y, halfW, 18).build());

		addLinkButton(panelX + 12 + halfW + 6, y, halfW, "Safe Point: " + status(cfg.safePoint), AutoBrewerController.LinkMode.SAFE_POINT);

		y += 34;
		discordField = new TextFieldWidget(this.textRenderer, panelX + 12, y, panelW - 24, 17, Text.literal("Discord Webhook"));
		discordField.setMaxLength(200);
		discordField.setPlaceholder(Text.literal("https://discord.com/api/webhooks/..."));
		discordField.setText(cfg.discordWebhookUrl);
		discordField.setChangedListener(t -> {
			cfg.discordWebhookUrl = t.trim();
			cfg.save();
		});
		this.addDrawableChild(discordField);

		y += 30;
		tgTokenField = new TextFieldWidget(this.textRenderer, panelX + 12, y, halfW, 17, Text.literal("Telegram Bot Token"));
		tgTokenField.setMaxLength(120);
		tgTokenField.setPlaceholder(Text.literal("Telegram Bot Token"));
		tgTokenField.setText(cfg.telegramBotToken);
		tgTokenField.setChangedListener(t -> {
			cfg.telegramBotToken = t.trim();
			cfg.save();
		});
		this.addDrawableChild(tgTokenField);

		tgChatField = new TextFieldWidget(this.textRenderer, panelX + 12 + halfW + 6, y, halfW, 17, Text.literal("Telegram Chat ID"));
		tgChatField.setMaxLength(40);
		tgChatField.setPlaceholder(Text.literal("Chat ID"));
		tgChatField.setText(cfg.telegramChatId);
		tgChatField.setChangedListener(t -> {
			cfg.telegramChatId = t.trim();
			cfg.save();
		});
		this.addDrawableChild(tgChatField);

		y += 24;
		this.addDrawableChild(ButtonWidget.builder(Text.literal("§bTest Alert"), b -> {
			if (this.client != null) {
				AutoBrewerClient.WEBHOOK.sendTestAlert(this.client, cfg);
			}
		}).dimensions(panelX + 12, y, 92, 18).build());
	}

	private void initSetupTab(int panelX, int panelW, int contentTop) {
		AutoBrewerController ctrl = AutoBrewerClient.CONTROLLER;
		AutoBrewerConfig cfg = ctrl.getConfig();
		int thirdW = (panelW - 24 - 12) / 3;
		int y = contentTop + 2;

		addLinkButton(panelX + 12, y, thirdW, "Stands (" + cfg.linkedStands.size() + "/4)", AutoBrewerController.LinkMode.STAND);
		addLinkButton(panelX + 12 + thirdW + 6, y, thirdW, "Supply: " + status(cfg.supplyChest), AutoBrewerController.LinkMode.SUPPLY_CHEST);
		addLinkButton(panelX + 12 + (thirdW + 6) * 2, y, thirdW, "Output: " + status(cfg.outputChest), AutoBrewerController.LinkMode.OUTPUT_CHEST);
		y += 21;
		addLinkButton(panelX + 12, y, thirdW, "Water: " + status(cfg.waterSource), AutoBrewerController.LinkMode.WATER);
		addLinkButton(panelX + 12 + thirdW + 6, y, thirdW, "Craft: " + status(cfg.craftingTable), AutoBrewerController.LinkMode.CRAFTING);
		addLinkButton(panelX + 12 + (thirdW + 6) * 2, y, thirdW, "Enchant: " + status(cfg.enchantingTable), AutoBrewerController.LinkMode.ENCHANTING);
		y += 21;
		addLinkButton(panelX + 12, y, thirdW, "Anvil: " + status(cfg.anvil), AutoBrewerController.LinkMode.ANVIL);
		addLinkButton(panelX + 12 + thirdW + 6, y, thirdW, "Smith: " + status(cfg.smithingTable), AutoBrewerController.LinkMode.SMITHING);
		addLinkButton(panelX + 12 + (thirdW + 6) * 2, y, thirdW, "Furnace: " + status(cfg.furnace), AutoBrewerController.LinkMode.FURNACE);

		int halfW = (panelW - 24 - 6) / 2;
		y += 23;
		this.addDrawableChild(ButtonWidget.builder(Text.literal("Speed: " + getSpeedName(cfg.clickDelayTicks)), b -> {
			int nextIdx = 0;
			for (int i = 0; i < SPEED_PRESETS.length; i++) {
				if (SPEED_PRESETS[i] == cfg.clickDelayTicks) {
					nextIdx = (i + 1) % SPEED_PRESETS.length;
					break;
				}
			}
			cfg.clickDelayTicks = SPEED_PRESETS[nextIdx];
			cfg.save();
			init();
		}).dimensions(panelX + 12, y, halfW, 18).build());

		String baritoneStatus = AutoBrewerClient.NAVIGATOR.isBaritoneAvailable()
				? (cfg.useBaritone ? "§aON" : "§7OFF")
				: "§83D A*";
		this.addDrawableChild(ButtonWidget.builder(Text.literal("Nav: " + baritoneStatus), b -> {
			cfg.useBaritone = !cfg.useBaritone;
			cfg.save();
			init();
		}).dimensions(panelX + 12 + halfW + 6, y, halfW, 18).build());

		y += 21;
		boolean aiOn = AutoBrewerClient.GEMINI.isSessionEnabled();
		this.addDrawableChild(ButtonWidget.builder(Text.literal("AI Chat/Msg: " + (aiOn ? "§aON" : "§7OFF")), b -> {
			AutoBrewerClient.GEMINI.setSessionEnabled(!aiOn);
			init();
		}).dimensions(panelX + 12, y, halfW, 18).build());

		int actW = (halfW - 6) / 3;
		this.addDrawableChild(ButtonWidget.builder(Text.literal("§bAuto-Scan"), b -> {
			if (this.client != null) {
				ctrl.autoScanNearbyStations(this.client);
				init();
			}
		}).dimensions(panelX + 12 + halfW + 6, y, actW + 4, 18).build());

		this.addDrawableChild(ButtonWidget.builder(Text.literal("Sound"), b -> {
			if (this.client != null) ctrl.playAlertSound(this.client, SoundEvents.ENTITY_WITHER_SPAWN);
		}).dimensions(panelX + 12 + halfW + 6 + actW + 7, y, actW - 1, 18).build());

		this.addDrawableChild(ButtonWidget.builder(Text.literal("Clear"), b -> {
			if (this.client != null) {
				ctrl.clearLinks(this.client);
				init();
			}
		}).dimensions(panelX + 12 + halfW + 6 + (actW * 2) + 9, y, actW - 3, 18).build());

		y += 32;
		apiKeyField = new TextFieldWidget(
				this.textRenderer, panelX + 12, y, panelW - 24, 17, Text.literal("Gemini API Key")
		);
		apiKeyField.setMaxLength(128);
		apiKeyField.setPlaceholder(Text.literal("Paste your Gemini API key (AQ. format supported)..."));
		apiKeyField.setText(cfg.geminiApiKey);
		apiKeyField.setChangedListener(text -> {
			cfg.geminiApiKey = text.trim();
			cfg.save();
		});
		this.addDrawableChild(apiKeyField);
	}

	private void addLinkButton(int x, int y, int w, String label, AutoBrewerController.LinkMode mode) {
		this.addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> {
			if (this.client != null) {
				AutoBrewerClient.CONTROLLER.setLinkMode(this.client, mode);
				this.client.setScreen(null);
			}
		}).dimensions(x, y, w, 18).build());
	}

	private static String status(AutoBrewerConfig.BlockPosData data) {
		return data != null ? "§aSet" : "§7None";
	}

	private static String getSpeedName(int delay) {
		for (int i = 0; i < SPEED_PRESETS.length; i++) {
			if (SPEED_PRESETS[i] == delay) return SPEED_NAMES[i];
		}
		return delay + "t";
	}

	private static Text getFooterToggleLabel() {
		if (AutoBrewerClient.CHEST_SCANNER.isScanning()) return Text.literal("§cStop Scan");
		if (AutoBrewerClient.ORDER_EXECUTOR.isRunning()) return Text.literal("§cStop Order");
		return AutoBrewerClient.CONTROLLER.isEnabled() ? Text.literal("§aAutoBrew: ON") : Text.literal("§7AutoBrew: OFF");
	}

	private boolean hasBaseIngredients(PotionRecipeRegistry.PotionDef def) {
		if (this.client == null) return false;
		if (AutoBrewerController.countWaterBottlesInPlayerInventory(this.client) <= 0
				&& AutoBrewerController.countItemInPlayerInventory(this.client, Items.GLASS_BOTTLE) <= 0) {
			return false;
		}
		for (Item item : def.getRequiredIngredients(PotionRecipeRegistry.Modifier.BASE, PotionRecipeRegistry.Form.DRINKABLE)) {
			if (AutoBrewerController.countItemInPlayerInventory(this.client, item) <= 0) return false;
		}
		return true;
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		int panelW = Math.min(520, this.width - 14);
		int panelX = (this.width - panelW) / 2;
		int panelTop = 14;
		int panelBottom = this.height - 12;

		// Sleek dark-slate outer frame + blue accent top bar
		context.fill(panelX, panelTop, panelX + panelW, panelBottom, 0xEC161920);
		context.fill(panelX, panelTop, panelX + panelW, panelTop + 2, 0xFF5B9BD5);
		context.fill(panelX, panelBottom - 1, panelX + panelW, panelBottom, 0xFF2D3545);
		context.fill(panelX, panelTop, panelX + 1, panelBottom, 0xFF2D3545);
		context.fill(panelX + panelW - 1, panelTop, panelX + panelW, panelBottom, 0xFF2D3545);

		Tab[] tabs = Tab.values();
		int tabW = (panelW - 24 - (tabs.length - 1) * 3) / tabs.length;
		int ax = panelX + 12 + activeTab.ordinal() * (tabW + 3);
		context.fill(ax, panelTop + 42, ax + tabW, panelTop + 44, 0xFF5B9BD5);

		super.render(context, mouseX, mouseY, delta);

		context.drawTextWithShadow(this.textRenderer, Text.literal("§fBaseCore AI §bv6.6"), panelX + 12, panelTop + 8, 0xFFFFFFFF);
		String statusRight = "§7" + (AutoBrewerClient.CHEST_SCANNER.isScanning()
				? "Scan " + AutoBrewerClient.CHEST_SCANNER.getProgressText()
				: (AutoBrewerClient.ORDER_EXECUTOR.isRunning()
				? AutoBrewerClient.ORDER_EXECUTOR.getStatus()
				: "Chests: " + AutoBrewerClient.CHEST_INDEX.getChestCount() + " • " + AutoBrewerClient.SURVIVAL.getStatus()));
		context.drawTextWithShadow(this.textRenderer, Text.literal(statusRight), panelX + panelW - 12 - this.textRenderer.getWidth(statusRight), panelTop + 8, 0xFFFFFFFF);

		int contentTop = panelTop + 48;
		int contentBottom = panelBottom - 30;

		if (activeTab == Tab.ORDER) {
			context.fill(panelX + 12, contentTop + 2, panelX + panelW - 12, contentBottom - 49, 0xFF1E222B);
			context.fill(panelX + 12, contentTop + 2, panelX + panelW - 12, contentTop + 3, 0xFF2D3545);
			List<String> lines = AutoBrewerClient.ORDER_EXECUTOR.getLogLines();
			if (lines.isEmpty()) {
				context.drawCenteredTextWithShadow(
						this.textRenderer,
						Text.literal("§7Tell Gemini to craft, smelt, enchant, upgrade, or brew in any language."),
						this.width / 2,
						contentTop + 30,
						0xFFFFFFFF
				);
			} else {
				int ly = contentTop + 8;
				int maxLines = Math.max(1, (contentBottom - 56 - ly) / 11);
				int start = Math.max(0, lines.size() - maxLines);
				for (int i = start; i < lines.size(); i++) {
					String line = lines.get(i);
					if (line.length() > 78) line = line.substring(0, 77) + "…";
					context.drawTextWithShadow(this.textRenderer, Text.literal(line), panelX + 18, ly, 0xFFFFFFFF);
					ly += 11;
				}
			}
		} else if (activeTab == Tab.STORAGE) {
			int sy = contentTop + 24;
			List<Map.Entry<String, Integer>> items = AutoBrewerClient.CHEST_INDEX.getAggregatedItems(storageFilter);
			String info = "§7Indexed: §f" + AutoBrewerClient.CHEST_INDEX.getChestCount() + " chests §8(click Scan All to auto-walk & index)";
			context.drawTextWithShadow(this.textRenderer, Text.literal(info), panelX + 12, sy, 0xFFFFFFFF);
			sy += 14;
			int shown = 0;
			int colW = (panelW - 24) / 2;
			for (Map.Entry<String, Integer> entry : items) {
				int col = shown % 2;
				int row = shown / 2;
				int ry = sy + row * 12;
				if (ry > contentBottom - 10) break;
				context.drawTextWithShadow(this.textRenderer, Text.literal("§f" + entry.getKey() + " §7x" + entry.getValue()), panelX + 12 + col * colW, ry, 0xFFFFFFFF);
				shown++;
			}
		} else if (activeTab == Tab.QUEUE) {
			List<PotionRecipeRegistry.QueueEntryData> queue = AutoBrewerClient.CONTROLLER.getConfig().queue;
			if (queue.isEmpty()) {
				context.drawCenteredTextWithShadow(this.textRenderer, Text.literal("§7Queue is empty."), this.width / 2, contentTop + 38, 0xFFFFFFFF);
			} else {
				int y = contentTop + 4;
				int maxVisible = Math.max(1, (contentBottom - y - 28) / 22);
				for (int i = 0; i < Math.min(queue.size(), maxVisible); i++) {
					context.fill(panelX + 12, y, panelX + panelW - 38, y + 18, 0xFF232730);
					context.drawTextWithShadow(this.textRenderer, Text.literal("§f" + (i + 1) + ". " + queue.get(i).formatLabel()), panelX + 18, y + 5, 0xFFFFFFFF);
					y += 22;
				}
			}
		} else if (activeTab == Tab.KITS) {
			int y = contentTop + 4;
			for (PotionRecipeRegistry.KitPreset kit : PotionRecipeRegistry.KIT_PRESETS) {
				context.fill(panelX + 12, y, panelX + panelW - 12, y + 31, 0xFF232730);
				context.drawTextWithShadow(this.textRenderer, Text.literal("§f" + kit.name()), panelX + 18, y + 6, 0xFFFFFFFF);
				context.drawTextWithShadow(this.textRenderer, Text.literal("§7" + kit.description()), panelX + 18, y + 18, 0xFFFFFFFF);
				y += 37;
			}
		} else if (activeTab == Tab.GUARD) {
			context.drawTextWithShadow(this.textRenderer, Text.literal("§7Discord Webhook URL (optional, saved locally):"), panelX + 12, contentTop + 48, 0xFFFFFFFF);
			context.drawTextWithShadow(this.textRenderer, Text.literal("§7Telegram Bot Token & Chat ID (optional):"), panelX + 12, contentTop + 78, 0xFFFFFFFF);
			AutoBrewerConfig cfg = AutoBrewerClient.CONTROLLER.getConfig();
			String hookState = AutoBrewerClient.WEBHOOK.isConfigured(cfg) ? "§aConfigured" : "§8Not configured";
			context.drawTextWithShadow(this.textRenderer, Text.literal("§7Alerts: " + hookState), panelX + 112, contentTop + 122, 0xFFFFFFFF);
		} else if (activeTab == Tab.SETUP) {
			context.drawTextWithShadow(this.textRenderer, Text.literal("§7Gemini API Key (saved locally, AQ. supported):"), panelX + 12, contentTop + 109, 0xFFFFFFFF);
		} else if (activeTab == Tab.POTIONS) {
			for (PotionButtonEntry entry : potionButtons) {
				if (entry.button().isHovered()) {
					context.drawTooltip(this.textRenderer, buildRecipeTooltip(entry.potion()), Optional.empty(), mouseX, mouseY);
					break;
				}
			}
		}
	}

	private List<Text> buildRecipeTooltip(PotionRecipeRegistry.PotionDef def) {
		List<Text> lines = new ArrayList<>();
		lines.add(Text.literal("§f" + def.displayName() + " Potion"));
		int waterCount = this.client != null ? AutoBrewerController.countWaterBottlesInPlayerInventory(this.client) : 0;
		lines.add(Text.literal((waterCount > 0 ? "§a• " : "§c• ") + "Water Bottle §7(" + waterCount + ")"));
		for (PotionRecipeRegistry.BrewStepTemplate step : def.baseSteps()) {
			int count = this.client != null ? AutoBrewerController.countItemInPlayerInventory(this.client, step.ingredient()) : 0;
			lines.add(Text.literal((count > 0 ? "§a• " : "§c• ") + step.ingredientName() + " §7(" + count + ")"));
		}
		int blazeCount = this.client != null ? AutoBrewerController.countItemInPlayerInventory(this.client, Items.BLAZE_POWDER) : 0;
		lines.add(Text.literal((blazeCount > 0 ? "§a• " : "§c• ") + "Blaze Powder (Fuel) §7(" + blazeCount + ")"));
		lines.add(Text.literal("§8Click to configure form & modifier"));
		return lines;
	}

	@Override
	public boolean shouldPause() {
		return false;
	}
}
