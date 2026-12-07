package com.yunexal.zomboid.items;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionType;

import java.util.ArrayList;
import java.util.List;

public final class CustomItems {

    public static NamespacedKey ITEM_KEY;

    private CustomItems() {}

    public static void init(Plugin plugin) {
        ITEM_KEY = new NamespacedKey(plugin, "zomboid_item_id");
    }

    private static ItemStack build(Material material, String id, String displayName, NamedTextColor color, String... loreLines) {
        return build(material, id, displayName, color, 1, null, loreLines);
    }

    private static ItemStack build(Material material, String id, String displayName, NamedTextColor color, int amount, Color potionTint, String... loreLines) {
        ItemStack item = new ItemStack(material, amount);
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof PotionMeta potionMeta) {
            potionMeta.setBasePotionType(PotionType.WATER);
            if (potionTint != null) {
                potionMeta.setColor(potionTint);
            }
            potionMeta.addItemFlags(ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        }
        meta.displayName(Component.text(displayName, color).decoration(TextDecoration.ITALIC, false));
        List<Component> lore = new ArrayList<>(loreLines.length);
        for (int i = 0; i < loreLines.length; i++) {
            NamedTextColor lineColor = (i == loreLines.length - 1) ? NamedTextColor.YELLOW : NamedTextColor.GRAY;
            lore.add(Component.text(loreLines[i], lineColor).decoration(TextDecoration.ITALIC, false));
        }
        meta.lore(lore);
        meta.getPersistentDataContainer().set(ITEM_KEY, PersistentDataType.STRING, id);
        item.setItemMeta(meta);
        return item;
    }

    public static ItemStack createCleanBandage() {
        return build(Material.PAPER, "clean_bandage", "Чиста лляна пов'язка", NamedTextColor.WHITE,
                "Зупиняє активну кровотечу без ризику сепсису",
                "Виварена в окропі або знезаражена спиртом",
                "ПКМ для перев'язки рани або напарника");
    }

    public static ItemStack createDirtyBandage() {
        return build(Material.PAPER, "dirty_bandage", "Брудна пов'язка", NamedTextColor.DARK_GRAY,
                "Екстрено зупиняє сильну кровотечу",
                "Може спричинити зараження без дезінфекції!",
                "Очистіть у киплячому казані над вогнем або самогоном");
    }

    public static ItemStack createSplint() {
        return build(Material.STICK, "splint", "Дерев'яна шина", NamedTextColor.GOLD,
                "Фіксує зламану кінцівку після падіння чи удару",
                "Знімає тяжку кульгавість, загоєння прискорюється біля багаття",
                "ПКМ для накладання шини");
    }

    public static ItemStack createSurgicalNeedle() {
        return build(Material.IRON_NUGGET, "surgical_needle", "Хірургічна голка з ниткою", NamedTextColor.AQUA,
                "Тонка сталева голка з лляною ниткою Ордену",
                "Зашиває глибокі рвані рани (Laceration) та латає одяг",
                "ПКМ або через меню /health для накладання швів");
    }

    public static ItemStack createWhetstone() {
        return build(Material.FLINT, "whetstone", "Точильний брусок", NamedTextColor.GRAY,
                "Дрібнозернистий камінь королівських зброярів",
                "Відновлює +35% міцності меча чи сокири в іншій руці",
                "ПКМ (тримаючи зброю в лівій руці або у слоті поруч)");
    }

    public static ItemStack createPurifiedCharcoal() {
        return build(Material.CHARCOAL, "purified_charcoal", "Активоване деревне вугілля", NamedTextColor.DARK_GRAY,
                "Очищений березовий сорбент алхіміків",
                "Знімає харчове отруєння, дизентерію та нудоту",
                "ПКМ для прийому всередину");
    }

    public static ItemStack createPainkillerTincture() {
        return build(Material.POTION, "painkiller_tincture", "Макова настоянка (Аналгетик)", NamedTextColor.LIGHT_PURPLE, 1, Color.fromRGB(185, 65, 160),
                "Концентрований еліксир польових хірургів",
                "Тимчасово блокує біль і штрафи від поранень на 90с",
                "Випийте для відновлення боєздатності");
    }

    public static ItemStack createSoapBar() {
        return build(Material.QUARTZ, "soap_bar", "Лужне мило з попелу", NamedTextColor.WHITE,
                "Змиває заражену кров та трупний бруд з одягу й рук",
                "Знижує шанс сепсису при перев'язці та запах для зомбі",
                "ПКМ біля води або казана для миття");
    }

    public static ItemStack createSmokedMeat() {
        return build(Material.COOKED_BEEF, "smoked_meat", "Копчена королівська солонина", NamedTextColor.GOLD,
                "Просолене та прокопчене на диму м'ясо",
                "Не псується в поході, відновлює +650 ккал та витривалість",
                "Поживний пайок далеких патрулів");
    }

    public static ItemStack createLockpick() {
        return build(Material.TRIPWIRE_HOOK, "lockpick", "Кована відмичка", NamedTextColor.YELLOW,
                "Тонкий сталевий гачок для замків та засувів",
                "Дозволяє тихо відкривати замкнені двері й сейфи Королівства",
                "ПКМ по замкнених дверях або скрині");
    }

    public static ItemStack createMedicalManual() {
        return build(Material.BOOK, "medical_manual", "Кодекс Вижившого (Тіло / Навички)", NamedTextColor.GOLD,
                "Особистий щоденник анатомії, професій та ремесел",
                "ЛКМ — відкрити Навички й Професії (/skills)",
                "ПКМ — відкрити Анатомічну Карту Тіла (/health)");
    }

    public static ItemStack createBoiledWater() {
        return build(Material.POTION, "boiled_water", "Кип'ячена вода", NamedTextColor.AQUA, 1, Color.fromRGB(80, 200, 255),
                "Очищена на вогні питна вода",
                "Безпечно відновлює 45% спраги (Shift+ПКМ по союзнику — напоїти)");
    }

    public static ItemStack createRawWater() {
        return build(Material.POTION, "raw_water", "Сира вода", NamedTextColor.DARK_GREEN, 1, Color.fromRGB(95, 115, 70),
                "Некип'ячена вода з водойми",
                "Небезпечна: дизентерія або бацили чуми!",
                "Прокип'ятіть на вогнищі, у печі чи казані над вогнем");
    }

    public static ItemStack createHerbalPoultice() {
        return build(Material.GREEN_DYE, "herbal_poultice", "Березовий дьоготь з травами", NamedTextColor.DARK_GREEN,
                "Середньовічний антисептик для ран",
                "Знезаражує свіжі подряпини та сповільнює чуму",
                "ПКМ для обробки ран або напарника");
    }

    public static ItemStack createHerbalTea() {
        return build(Material.POTION, "herbal_tea", "Цілющий трав'яний відвар", NamedTextColor.GREEN, 1, Color.fromRGB(60, 175, 95),
                "Зігріваючий настій на кип'яченій воді",
                "Відновлює здоров'я (+2.5 серця), 30% спраги та зігріває");
    }

    public static ItemStack createFermentedMash() {
        return build(Material.HONEY_BOTTLE, "fermented_mash", "Зернова брага", NamedTextColor.DARK_GRAY,
                "Напівфабрикат для перегонки",
                "Непридатна для пиття в сирому вигляді",
                "Переженіть у печі або на багатті в Міцний самогон");
    }

    public static ItemStack createMoonshine() {
        return build(Material.HONEY_BOTTLE, "moonshine", "Міцний самогон", NamedTextColor.GOLD,
                "Опікучий хлібний дистилят ордену",
                "Знімає паніку, знезаражує свіжі рани та очищує бинти",
                "ПКМ для вживання");
    }

    public static ItemStack createDecoyStone() {
        return build(Material.SNOWBALL, "decoy_stone", "Кам'яна приманка", NamedTextColor.GRAY,
                "Важкий уламок каміння для відволікання",
                "Створює гучний звук падіння на 30 блоків",
                "ПКМ — кинути вбік від себе");
    }

    public static ItemStack createSignalTorch() {
        return build(Material.SOUL_TORCH, "signal_torch", "Сигнальний смолоскип", NamedTextColor.AQUA,
                "Сірчаний факел сторожової варти",
                "Яскраво горить, відлякує нічний холод та світить у темряві",
                "Тримайте у руці для тепла чи встановіть біля табору");
    }

    public static ItemStack createWoodenStakes() {
        return build(Material.OAK_FENCE, "wooden_stakes", "Загострені кілки-рогатки", NamedTextColor.GOLD,
                "Захисне укріплення перед барикадами",
                "Пошкоджують і сповільнюють мерців, що лізуть до дверей",
                "Встановіть перед входом або вікном");
    }

    public static ItemStack createIronScrap() {
        return build(Material.IRON_NUGGET, "iron_scrap", "Іржавий залізний брухт", NamedTextColor.GRAY,
                "Уламки зброї та старої броні",
                "Можна переплавити в печі у залізний злиток",
                "Джерело металу для ремонту та знарядь");
    }

    public static ItemStack createCrowbar() {
        return build(Material.IRON_SHOVEL, "crowbar", "Залізний лом", NamedTextColor.WHITE,
                "Інструмент розвідника й мародера",
                "Тихо знімає свої барикади (Shift+ПКМ) або трощить чужі",
                "Незамінний при зломі старих застав");
    }

    public static String getItemId(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta() || ITEM_KEY == null) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(ITEM_KEY, PersistentDataType.STRING);
    }

    public static boolean isCustomItem(ItemStack item, String id) {
        return id != null && id.equals(getItemId(item));
    }
}
