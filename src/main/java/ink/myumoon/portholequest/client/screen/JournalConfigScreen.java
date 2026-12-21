package ink.myumoon.portholequest.client.screen;

import ink.myumoon.portholequest.Config;
import ink.myumoon.portholequest.model.ListFilter;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.ForgeConfigSpec.ConfigValue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/** Edits the existing client TOML through Forge's Mods screen. */
public final class JournalConfigScreen extends Screen {
    private final Screen parent;
    private final List<Setting> settings = new ArrayList<>();
    private SettingList list;
    private Button save;

    public JournalConfigScreen(Screen parent) {
        super(label("title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        double scroll = list == null ? 0 : list.getScrollAmount();
        if (settings.isEmpty()) buildSettings();
        list = addRenderableWidget(new SettingList());
        list.setScrollAmount(scroll);
        int center = width / 2;
        save = addRenderableWidget(Button.builder(Component.translatable("gui.done"), ignored -> {
            settings.forEach(setting -> setting.write().run());
            Config.SPEC.save();
            onClose();
        }).bounds(center - 123, height - 28, 120, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), ignored -> onClose())
                .bounds(center + 3, height - 28, 120, 20).build());
        updateSaveButton();
    }

    private void buildSettings() {
        choice(Config.DEFAULT_LIST_FILTER, List.of(ListFilter.values()),
                mode -> Component.translatable("ui.portholequest.filter." + mode.name().toLowerCase(Locale.ROOT)));
        toggle(Config.DEFAULT_CHAPTER_EXPANDED);
        toggle(Config.SHOW_CHAPTER_PROGRESS);
        toggle(Config.SHOW_CHAPTER_DETAIL_PROGRESS);
        toggle(Config.FLOWCHART_ENABLED);
        choice(Config.FLOWCHART_COMPUTE_TIMING, List.of(Config.FlowchartComputeTiming.values()),
                timing -> Component.literal(timing.name()));
        choice(Config.QUEST_DETAIL_HEADER_LAYOUT, List.of(Config.DetailHeaderLayout.values()),
                Config.DetailHeaderLayout::getTranslatedName);
        choice(Config.CHAPTER_DETAIL_HEADER_LAYOUT, List.of(Config.DetailHeaderLayout.values()),
                Config.DetailHeaderLayout::getTranslatedName);
        number(Config.MAX_DETAIL_HISTORY, 1, 256);
        number(Config.DESCRIPTION_PREVIEW_LINES, 1, 50);
        number(Config.DESCRIPTION_DIALOG_LINES, 2, 100);
        choice(Config.BLANK_DETAIL_MODE, List.of(Config.BlankDetailMode.values()),
                mode -> label("blankDetailMode." + mode.name().toLowerCase(Locale.ROOT)));
        edit(Config.BLANK_DETAIL_BOOK_TITLE_COLOR, text -> text.matches("#[0-9a-fA-F]{6}") ? text : null);
        edit(Config.BLANK_DETAIL_IMAGE, text -> !text.isBlank() && ResourceLocation.tryParse(text) != null ? text : null);
        number(Config.BLANK_DETAIL_IMAGE_WIDTH, 1, 192);
        number(Config.BLANK_DETAIL_IMAGE_HEIGHT, 1, 176);
        number(Config.BLANK_DETAIL_TEXTURE_WIDTH, 1, 4096);
        number(Config.BLANK_DETAIL_TEXTURE_HEIGHT, 1, 4096);
        toggle(Config.REPLACE_PINNED_QUEST_HUD);
    }

    private void number(ConfigValue<Integer> value, int min, int max) {
        edit(value, text -> {
            try {
                int number = Integer.parseInt(text);
                return number >= min && number <= max ? number : null;
            } catch (NumberFormatException ignored) {
                return null;
            }
        });
    }

    private void toggle(ConfigValue<Boolean> value) {
        addChoice(value, CycleButton.onOffBuilder());
    }

    private <T> void choice(ConfigValue<T> value, List<T> options, Function<T, Component> text) {
        addChoice(value, CycleButton.builder(text).withValues(options));
    }

    private <T> void addChoice(ConfigValue<T> value, CycleButton.Builder<T> builder) {
        String key = key(value);
        var button = builder.withInitialValue(value.get()).displayOnlyValue()
                .create(0, 0, 135, 20, label(key));
        button.setTooltip(Tooltip.create(label(key + ".tooltip")));
        settings.add(new Setting(label(key), button, () -> value.set(button.getValue())));
    }

    private <T> void edit(ConfigValue<T> value, Function<String, T> parse) {
        String key = key(value);
        var field = new ValidatedEditBox(label(key), text -> parse.apply(text) != null);
        field.setMaxLength(256);
        field.setValue(value.get().toString());
        field.setTooltip(Tooltip.create(label(key + ".tooltip")));
        field.setResponder(ignored -> updateSaveButton());
        settings.add(new Setting(label(key), field, () -> value.set(parse.apply(field.getValue()))));
    }

    private void updateSaveButton() {
        boolean valid = true;
        for (Setting setting : settings) {
            if (setting.widget() instanceof ValidatedEditBox field) {
                boolean accepted = field.valid.test(field.getValue());
                field.setTextColor(accepted ? 0xE0E0E0 : 0xFF5555);
                valid &= accepted;
            }
        }
        if (save != null) save.active = valid;
    }

    private static Component label(String key) {
        return Component.translatable("portholequest.configuration." + key);
    }

    private static String key(ConfigValue<?> value) {
        return value.getPath().get(1);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(font, title, width / 2, 13, 0xFFFFFF);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    private record Setting(Component title, AbstractWidget widget, Runnable write) {}

    private final class ValidatedEditBox extends EditBox {
        private final java.util.function.Predicate<String> valid;

        private ValidatedEditBox(Component label, java.util.function.Predicate<String> valid) {
            super(JournalConfigScreen.this.font, 0, 0, 135, 20, label);
            this.valid = valid;
        }
    }

    private final class SettingList extends ContainerObjectSelectionList<SettingRow> {
        private SettingList() {
            super(JournalConfigScreen.this.minecraft, JournalConfigScreen.this.width,
                    JournalConfigScreen.this.height, 32, JournalConfigScreen.this.height - 34, 24);
            settings.forEach(setting -> addEntry(new SettingRow(setting)));
        }

        @Override
        public int getRowWidth() { return Math.min(width - 32, 380); }

        @Override
        protected int getScrollbarPosition() { return width / 2 + getRowWidth() / 2 + 4; }
    }

    private final class SettingRow extends ContainerObjectSelectionList.Entry<SettingRow> {
        private final Setting setting;

        private SettingRow(Setting setting) { this.setting = setting; }

        @Override
        public List<AbstractWidget> children() { return List.of(setting.widget()); }

        @Override
        public List<AbstractWidget> narratables() { return children(); }

        @Override
        public void render(GuiGraphics graphics, int index, int y, int x, int width, int height,
                           int mouseX, int mouseY, boolean hovered, float delta) {
            int fieldWidth = Math.min(150, width / 2);
            graphics.drawString(font, font.plainSubstrByWidth(setting.title().getString(), width - fieldWidth - 6),
                    x, y + 6, 0xFFFFFF, false);
            setting.widget().setWidth(fieldWidth);
            setting.widget().setPosition(x + width - fieldWidth, y);
            setting.widget().render(graphics, mouseX, mouseY, delta);
        }
    }
}
