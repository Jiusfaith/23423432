package dev.retexture;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import java.util.*;

public class EditorScreen extends Screen {
    private static final int CELL = 22, COLS = 8;
    private final Preview preview = new Preview();
    private final PackIO.Pack saved;
    private final Rules.Rule rule;
    private final boolean editing;
    private final List<String> packs = PackIO.packs();
    private PackIO.Pack data = PackIO.read("vanilla"), pickedFrom;
    private List<PackIO.Asset> shown = List.of();
    private PackIO.Asset picked;
    private int pack, page, rows;
    private boolean models;
    private String search = "", status = "";

    public EditorScreen(Rules.Rule edit) {
        super(Component.literal("Retexture Studio"));
        editing = edit != null;
        rule = editing ? edit : new Rules.Rule();
        saved = editing ? PackIO.stored(rule) : null;
    }

    @Override protected void init() {
        rows = Math.max(1, (height - 122) / CELL);
        shown = data.assets().stream().filter(t -> t.model() == models).filter(t -> t.path().toLowerCase(Locale.ROOT).contains(search.toLowerCase(Locale.ROOT))).toList();
        int per = COLS * rows;
        page = Math.max(0, Math.min(page, (shown.size() - 1) / per));

        button("Pack: " + font.plainSubstrByWidth(packs.get(pack), 130), 10, 20, 176, () -> {
            pack = (pack + 1) % packs.size();
            data = PackIO.read(packs.get(pack));
            page = 0;
            rebuildWidgets();
        });
        EditBox box = field(10, 44, 176, search, "Search");
        box.setResponder(s -> { if (!s.equals(search)) { search = s; page = 0; rebuildWidgets(); setFocused(null); focusSearch(); } });
        for (int i = 0; i < per && page * per + i < shown.size(); i++) {
            PackIO.Asset t = shown.get(page * per + i);
            button("", cellX(i), cellY(i), 20, () -> { picked = t; pickedFrom = data; });
        }
        tab("Textures", 43, false);
        tab("Models", 99, true);
        for (int i = 0; i < 9; i++) {
            int slot = i;
            button("", 6 + i * 21, height - 48, 20, () -> useSlot(slot));
        }
        button("<", 10, height - 26, 30, () -> { page--; rebuildWidgets(); });
        button(">", 156, height - 26, 30, () -> { page++; rebuildWidgets(); });

        int x = 200, w = Math.min(180, width - x - 10);
        field(x, 20, w, rule.item, "Target item").setResponder(s -> rule.item = s.contains(":") ? s.trim() : "minecraft:" + s.trim());
        field(x, 44, w, rule.name, "Custom name").setResponder(s -> rule.name = s);
        toggle(x, 68, w, () -> rule.onlyNamed ? "Only when named: ON" : "Only when named: OFF (always)", () -> rule.onlyNamed = !rule.onlyNamed);
        toggle(x, 90, w, () -> "Match: " + (rule.contains ? "contains" : "exact"), () -> rule.contains = !rule.contains);
        toggle(x, 112, w, () -> "Case-sensitive: " + (rule.caseSensitive ? "yes" : "no"), () -> rule.caseSensitive = !rule.caseSensitive);
        button("Save rule", x, 136, w, this::save);
        button("Name colors", x, height - 26, w / 2 - 1, () -> minecraft.setScreen(new ColorScreen()));
        button("Change keys", x + w / 2 + 1, height - 26, w / 2 - 1,
                () -> minecraft.setScreen(new KeyBindsScreen(this, minecraft.options)));
        button("Rules / Export", x, 158, w, () -> minecraft.setScreen(new RulesScreen()));
    }

    private void tab(String label, int x, boolean showModels) {
        Button b = Button.builder(Component.literal(label), press -> { models = showModels; page = 0; rebuildWidgets(); })
                .bounds(x, height - 26, 54, 20).build();
        b.active = models != showModels;
        addRenderableWidget(b);
    }

    /** Fills the rule from a hotbar item, so custom SMP items need no typing. */
    private void useSlot(int slot) {
        ItemStack stack = minecraft.player.getInventory().getItem(slot);
        if (stack.isEmpty()) { status = "That slot is empty"; return; }
        rule.item = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        boolean named = stack.has(DataComponents.CUSTOM_NAME)
                || !stack.getHoverName().getString().equals(stack.getItem().getName(new ItemStack(stack.getItem())).getString());
        rule.onlyNamed = named;
        rule.name = named ? stack.getHoverName().getString() : "";
        rule.contains = false;
        status = "Picked: " + stack.getHoverName().getString();
        rebuildWidgets();
    }

    private void focusSearch() {
        for (var c : children()) if (c instanceof EditBox e && e.getMessage().getString().equals("Search")) setFocused(e);
    }
    private int cellX(int i) { return 10 + i % COLS * CELL; }
    private int cellY(int i) { return 68 + i / COLS * CELL; }

    private void button(String label, int x, int y, int w, Runnable r) {
        addRenderableWidget(Button.builder(Component.literal(label), b -> r.run()).bounds(x, y, w, 20).build());
    }
    private void toggle(int x, int y, int w, java.util.function.Supplier<String> label, Runnable r) {
        addRenderableWidget(Button.builder(Component.literal(label.get()), b -> {
            r.run(); b.setMessage(Component.literal(label.get()));
        }).bounds(x, y, w, 20).build());
    }
    private EditBox field(int x, int y, int w, String value, String hint) {
        EditBox e = new EditBox(font, x, y, w, 20, Component.literal(hint));
        e.setMaxLength(100);
        e.setValue(value);
        e.setHint(Component.literal(hint));
        return addRenderableWidget(e);
    }

    private void save() {
        try {
            if (rule.onlyNamed && rule.name.isEmpty()) { status = "Enter a name"; return; }
            Identifier id = Identifier.tryParse(rule.item);
            if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) { status = "Unknown item"; return; }
            if (picked == null && !editing) { status = "Pick a texture"; return; }
            if (picked != null) PackIO.store(rule, pickedFrom, picked);
            if (!Rules.list.contains(rule)) Rules.list.add(rule);
            Rules.save();
            PackIO.apply();
            minecraft.setScreen(new RulesScreen());
        } catch (Exception e) { status = "Error: " + e.getMessage(); e.printStackTrace(); }
    }

    @Override public void render(GuiGraphics g, int mx, int my, float delta) {
        super.render(g, mx, my, delta);
        g.drawString(font, title, 10, 6, 0xFFFFFFFF);
        int per = COLS * rows;
        for (int i = 0; i < per && page * per + i < shown.size(); i++) {
            PackIO.Asset t = shown.get(page * per + i);
            preview.draw(g, data, t.path(), cellX(i) + 2, cellY(i) + 2, 16, (float) Math.PI / 4);
            if (mx >= cellX(i) && mx < cellX(i) + 20 && my >= cellY(i) && my < cellY(i) + 20)
                g.setTooltipForNextFrame(font, Component.literal(packs.get(pack) + ": " + t.path()), mx, my);
        }
        boolean side = width >= 470; // next to the controls if there is room, else below them
        int size = Math.max(32, side ? Math.min(width - 400, height - 60) : height - 208);
        int px = side ? 390 : 200, py = side ? 20 : 182;
        g.fill(px, py, px + size, py + size, 0x80000000);
        float spin = (System.currentTimeMillis() % 8000) / 8000f * (float) (Math.PI * 2);
        if (picked != null) preview.draw(g, pickedFrom, picked.path(), px, py, size, spin);
        else if (saved != null) preview.draw(g, saved, "assets/retexture/models/item/" + rule.id + ".json", px, py, size, spin);
        g.drawString(font, status, 200, 6, 0xFFFFFF55);
        for (int i = 0; i < 9; i++)
            g.renderItem(minecraft.player.getInventory().getItem(i), 8 + i * 21, height - 46);
    }

    @Override public void removed() {
        preview.close();
        super.removed();
    }
}
