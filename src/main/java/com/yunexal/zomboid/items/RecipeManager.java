package com.yunexal.zomboid.items;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.CampfireRecipe;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class RecipeManager implements Listener {

    public record GuideEntry(String title, String category, String method, ItemStack result, List<String> ingredients) {}

    private final Plugin plugin;
    private final List<GuideEntry> guideEntries = new ArrayList<>();

    public RecipeManager(Plugin plugin) {
        this.plugin = plugin;
    }

    public List<GuideEntry> getGuideEntries() {
        return Collections.unmodifiableList(guideEntries);
    }

    public void registerAll() {
        guideEntries.clear();

        // 1. Dirty bandage: Paper + String (raw rag wrap)
        ItemStack dirtyBandage = CustomItems.createDirtyBandage();
        ShapelessRecipe dirtyBandageRecipe = new ShapelessRecipe(new NamespacedKey(plugin, "recipe_dirty_bandage"), dirtyBandage);
        dirtyBandageRecipe.addIngredient(Material.PAPER);
        dirtyBandageRecipe.addIngredient(Material.STRING);
        Bukkit.addRecipe(dirtyBandageRecipe);
        guideEntries.add(new GuideEntry("Сира/Брудна пов'язка", "Медицина", "Верстак", dirtyBandage,
                List.of("1x Папір", "1x Нитка")));

        // 2. Clean bandage: White Wool + String
        ItemStack cleanBandage = CustomItems.createCleanBandage();
        ShapelessRecipe woolBandageRecipe = new ShapelessRecipe(new NamespacedKey(plugin, "recipe_clean_bandage"), cleanBandage);
        woolBandageRecipe.addIngredient(Material.WHITE_WOOL);
        woolBandageRecipe.addIngredient(Material.STRING);
        Bukkit.addRecipe(woolBandageRecipe);
        guideEntries.add(new GuideEntry("Чиста лляна пов'язка (тканина)", "Медицина", "Верстак", cleanBandage,
                List.of("1x Біла вовна", "1x Нитка")));

        // 3. Sterilize dirty bandage with moonshine (handled via Prepare/Craft check so PDC is respected)
        ShapelessRecipe sterilizeDummy = new ShapelessRecipe(new NamespacedKey(plugin, "recipe_sterilize_bandage"), cleanBandage.clone());
        sterilizeDummy.addIngredient(Material.PAPER);
        sterilizeDummy.addIngredient(Material.HONEY_BOTTLE);
        Bukkit.addRecipe(sterilizeDummy);
        guideEntries.add(new GuideEntry("Знезараження пов'язки спиртом", "Медицина", "Верстак або Казан над вогнем", cleanBandage,
                List.of("1x Брудна пов'язка + 1x Міцний самогон", "(або ПКМ по киплячому казану над вогнем)")));

        // 4. Splint
        ItemStack splint = CustomItems.createSplint();
        ShapedRecipe splintRecipe = new ShapedRecipe(new NamespacedKey(plugin, "recipe_splint"), splint);
        splintRecipe.shape(" S ", " S ", " L ");
        splintRecipe.setIngredient('S', Material.STICK);
        splintRecipe.setIngredient('L', Material.STRING);
        Bukkit.addRecipe(splintRecipe);
        guideEntries.add(new GuideEntry("Дерев'яна шина", "Медицина", "Верстак", splint,
                List.of("2x Палиця (вертикально)", "1x Нитка")));

        // 5. Herbal poultice
        ItemStack poultice = CustomItems.createHerbalPoultice();
        ShapelessRecipe poulticeRecipe = new ShapelessRecipe(new NamespacedKey(plugin, "recipe_poultice"), poultice);
        poulticeRecipe.addIngredient(Material.POPPY);
        poulticeRecipe.addIngredient(Material.DANDELION);
        poulticeRecipe.addIngredient(Material.BOWL);
        Bukkit.addRecipe(poulticeRecipe);
        guideEntries.add(new GuideEntry("Березовий дьоготь з травами", "Медицина", "Верстак", poultice,
                List.of("1x Мак", "1x Кульбаба", "1x Миска")));

        // 6. Herbal tea (heals HP & warms)
        ItemStack tea = CustomItems.createHerbalTea();
        ShapelessRecipe teaRecipe = new ShapelessRecipe(new NamespacedKey(plugin, "recipe_herbal_tea"), tea);
        teaRecipe.addIngredient(Material.POTION);
        teaRecipe.addIngredient(Material.POPPY);
        teaRecipe.addIngredient(Material.SWEET_BERRIES);
        Bukkit.addRecipe(teaRecipe);
        guideEntries.add(new GuideEntry("Цілющий трав'яний відвар", "Медицина / Тепло", "Верстак (з Кип'яченою водою!)", tea,
                List.of("1x Кип'ячена вода", "1x Мак", "1x Солодкі ягоди")));

        // 7. Fermented mash -> Moonshine
        ItemStack mash = CustomItems.createFermentedMash();
        ShapelessRecipe mashRecipe = new ShapelessRecipe(new NamespacedKey(plugin, "recipe_fermented_mash"), mash);
        mashRecipe.addIngredient(Material.WHEAT);
        mashRecipe.addIngredient(Material.SUGAR);
        mashRecipe.addIngredient(Material.APPLE);
        mashRecipe.addIngredient(Material.GLASS_BOTTLE);
        Bukkit.addRecipe(mashRecipe);
        guideEntries.add(new GuideEntry("Зернова брага", "Дистиляція", "Верстак", mash,
                List.of("1x Пшениця", "1x Цукор", "1x Яблуко", "1x Скляна пляшка")));

        ItemStack moonshine = CustomItems.createMoonshine();
        FurnaceRecipe moonshineFurnace = new FurnaceRecipe(
                new NamespacedKey(plugin, "recipe_moonshine_furnace"),
                moonshine,
                new RecipeChoice.ExactChoice(mash),
                0.5f,
                160
        );
        Bukkit.addRecipe(moonshineFurnace);
        CampfireRecipe moonshineCampfire = new CampfireRecipe(
                new NamespacedKey(plugin, "recipe_moonshine_campfire"),
                moonshine,
                new RecipeChoice.ExactChoice(mash),
                0.5f,
                220
        );
        Bukkit.addRecipe(moonshineCampfire);
        guideEntries.add(new GuideEntry("Міцний самогон", "Медицина / Психіка", "Піч або Багаття", moonshine,
                List.of("Перегнати 1x Зернова брага на вогні")));

        // 8. Decoy stone (Gravel -> 2x Stone)
        ItemStack decoy2 = CustomItems.createDecoyStone();
        decoy2.setAmount(2);
        ShapelessRecipe decoyRecipe = new ShapelessRecipe(new NamespacedKey(plugin, "recipe_decoy_stone"), decoy2);
        decoyRecipe.addIngredient(Material.GRAVEL);
        Bukkit.addRecipe(decoyRecipe);
        guideEntries.add(new GuideEntry("Кам'яна приманка (2 шт)", "Стелс / Тактика", "Інвентар / Верстак", decoy2,
                List.of("1x Гравій -> 2x Кам'яна приманка")));

        // 9. Signal torch
        ItemStack signalTorch = CustomItems.createSignalTorch();
        ShapelessRecipe torchRecipe = new ShapelessRecipe(new NamespacedKey(plugin, "recipe_signal_torch"), signalTorch);
        torchRecipe.addIngredient(Material.TORCH);
        torchRecipe.addIngredient(Material.COAL);
        Bukkit.addRecipe(torchRecipe);
        guideEntries.add(new GuideEntry("Сигнальний смолоскип", "Тепло / Світло", "Інвентар / Верстак", signalTorch,
                List.of("1x Смолоскип", "1x Вугілля")));

        // 10. Wooden stakes (3 sticks + oak planks -> 2 stakes)
        ItemStack stakes2 = CustomItems.createWoodenStakes();
        stakes2.setAmount(2);
        ShapedRecipe stakesRecipe = new ShapedRecipe(new NamespacedKey(plugin, "recipe_wooden_stakes"), stakes2);
        stakesRecipe.shape("S S", "PSP", "P P");
        stakesRecipe.setIngredient('S', Material.STICK);
        stakesRecipe.setIngredient('P', new RecipeChoice.MaterialChoice(
                Material.OAK_PLANKS, Material.SPRUCE_PLANKS, Material.BIRCH_PLANKS, Material.DARK_OAK_PLANKS
        ));
        Bukkit.addRecipe(stakesRecipe);
        guideEntries.add(new GuideEntry("Загострені кілки (2 шт)", "Оборона притулку", "Верстак", stakes2,
                List.of("3x Палиці + 3x Будь-які дошки")));

        // 11. Iron scrap smelting + Crowbar
        ItemStack ironIngot = new ItemStack(Material.IRON_INGOT);
        ShapedRecipe scrapCraft = new ShapedRecipe(new NamespacedKey(plugin, "recipe_iron_from_scrap"), ironIngot);
        scrapCraft.shape("SS", "SS");
        scrapCraft.setIngredient('S', new RecipeChoice.ExactChoice(CustomItems.createIronScrap()));
        Bukkit.addRecipe(scrapCraft);
        guideEntries.add(new GuideEntry("Залізний злиток із брухту", "Крафт / Ресурси", "Верстак 2x2", ironIngot,
                List.of("4x Іржавий залізний брухт (з лицарів/руїн)")));

        ItemStack crowbar = CustomItems.createCrowbar();
        ShapedRecipe crowbarRecipe = new ShapedRecipe(new NamespacedKey(plugin, "recipe_crowbar"), crowbar);
        crowbarRecipe.shape(" II", " I ", " I ");
        crowbarRecipe.setIngredient('I', Material.IRON_INGOT);
        Bukkit.addRecipe(crowbarRecipe);
        guideEntries.add(new GuideEntry("Залізний лом", "Рейд / Барикади", "Верстак", crowbar,
                List.of("4x Залізний злиток (гаком вгору)")));

        // 12. Surgical Needle (Iron Nugget + String)
        ItemStack needle = CustomItems.createSurgicalNeedle();
        ShapelessRecipe needleRecipe = new ShapelessRecipe(new NamespacedKey(plugin, "recipe_surgical_needle"), needle);
        needleRecipe.addIngredient(Material.IRON_NUGGET);
        needleRecipe.addIngredient(Material.STRING);
        Bukkit.addRecipe(needleRecipe);
        guideEntries.add(new GuideEntry("Хірургічна голка з ниткою", "Хірургія / Тіло", "Інвентар / Верстак", needle,
                List.of("1x Залізний самородок", "1x Нитка")));

        // 13. Whetstone (Flint + Cobblestone)
        ItemStack whetstone = CustomItems.createWhetstone();
        ShapelessRecipe whetstoneRecipe = new ShapelessRecipe(new NamespacedKey(plugin, "recipe_whetstone"), whetstone);
        whetstoneRecipe.addIngredient(Material.FLINT);
        whetstoneRecipe.addIngredient(Material.COBBLESTONE);
        Bukkit.addRecipe(whetstoneRecipe);
        guideEntries.add(new GuideEntry("Точильний брусок", "Зброярство / Ремонт", "Інвентар / Верстак", whetstone,
                List.of("1x Кремінь", "1x Кругляк")));

        // 14. Purified Charcoal (Charcoal + Bowl)
        ItemStack charcoal = CustomItems.createPurifiedCharcoal();
        ShapelessRecipe charcoalRecipe = new ShapelessRecipe(new NamespacedKey(plugin, "recipe_purified_charcoal"), charcoal);
        charcoalRecipe.addIngredient(Material.CHARCOAL);
        charcoalRecipe.addIngredient(Material.BOWL);
        Bukkit.addRecipe(charcoalRecipe);
        guideEntries.add(new GuideEntry("Активоване деревне вугілля", "Медицина / Отруєння", "Інвентар / Верстак", charcoal,
                List.of("1x Деревне вугілля", "1x Миска")));

        // 15. Painkiller Tincture (Boiled Water + 2x Poppy)
        ItemStack painkiller = CustomItems.createPainkillerTincture();
        ShapelessRecipe painkillerRecipe = new ShapelessRecipe(new NamespacedKey(plugin, "recipe_painkiller_tincture"), painkiller);
        painkillerRecipe.addIngredient(Material.POTION);
        painkillerRecipe.addIngredient(Material.POPPY);
        painkillerRecipe.addIngredient(Material.POPPY);
        Bukkit.addRecipe(painkillerRecipe);
        guideEntries.add(new GuideEntry("Макова настоянка (Аналгетик)", "Хірургія / Біль", "Верстак", painkiller,
                List.of("1x Кип'ячена вода", "2x Мак")));

        // 16. Soap Bar (Charcoal + Bone Meal + Porkchop/Beef)
        ItemStack soap = CustomItems.createSoapBar();
        ShapelessRecipe soapRecipe = new ShapelessRecipe(new NamespacedKey(plugin, "recipe_soap_bar"), soap);
        soapRecipe.addIngredient(Material.CHARCOAL);
        soapRecipe.addIngredient(Material.BONE_MEAL);
        soapRecipe.addIngredient(new RecipeChoice.MaterialChoice(Material.PORKCHOP, Material.BEEF, Material.MUTTON, Material.ROTTEN_FLESH));
        Bukkit.addRecipe(soapRecipe);
        guideEntries.add(new GuideEntry("Лужне мило з попелу", "Гігієна / Кров", "Верстак", soap,
                List.of("1x Деревне вугілля", "1x Кісткове борошно", "1x Сире м'ясо (жир)")));

        // 17. Smoked Meat (Cooked Beef + Charcoal)
        ItemStack smokedMeat = CustomItems.createSmokedMeat();
        ShapelessRecipe smokedRecipe = new ShapelessRecipe(new NamespacedKey(plugin, "recipe_smoked_meat"), smokedMeat);
        smokedRecipe.addIngredient(new RecipeChoice.MaterialChoice(Material.COOKED_BEEF, Material.COOKED_PORKCHOP, Material.COOKED_MUTTON));
        smokedRecipe.addIngredient(Material.CHARCOAL);
        Bukkit.addRecipe(smokedRecipe);
        guideEntries.add(new GuideEntry("Копчена королівська солонина", "Провізія / Калорії", "Інвентар / Верстак", smokedMeat,
                List.of("1x Смажене м'ясо", "1x Деревне вугілля")));

        // 18. Lockpick (2x Iron Nugget + 1x Stick)
        ItemStack lockpick = CustomItems.createLockpick();
        ShapelessRecipe lockpickRecipe = new ShapelessRecipe(new NamespacedKey(plugin, "recipe_lockpick"), lockpick);
        lockpickRecipe.addIngredient(Material.IRON_NUGGET);
        lockpickRecipe.addIngredient(Material.IRON_NUGGET);
        lockpickRecipe.addIngredient(Material.STICK);
        Bukkit.addRecipe(lockpickRecipe);
        guideEntries.add(new GuideEntry("Кована відмичка", "Стелс / Злом", "Інвентар / Верстак", lockpick,
                List.of("2x Залізний самородок", "1x Палиця")));
    }

    @EventHandler
    public void onPrepareCustomCraft(PrepareItemCraftEvent event) {
        CraftingInventory inv = event.getInventory();
        ItemStack result = inv.getResult();
        if (result == null) return;

        // Protect herbal tea from raw water: require boiled_water
        if (CustomItems.isCustomItem(result, "herbal_tea")) {
            boolean hasBoiled = false;
            for (ItemStack m : inv.getMatrix()) {
                if (CustomItems.isCustomItem(m, "boiled_water")) {
                    hasBoiled = true;
                    break;
                }
            }
            if (!hasBoiled) {
                inv.setResult(null);
            }
            return;
        }

        // Protect sterilize_bandage: require dirty_bandage + moonshine
        if (CustomItems.isCustomItem(result, "clean_bandage")) {
            boolean hasHoneyBottle = false;
            boolean hasMoonshine = false;
            boolean hasDirtyBandage = false;
            for (ItemStack m : inv.getMatrix()) {
                if (m == null) continue;
                if (m.getType() == Material.HONEY_BOTTLE) {
                    hasHoneyBottle = true;
                    if (CustomItems.isCustomItem(m, "moonshine")) hasMoonshine = true;
                }
                if (CustomItems.isCustomItem(m, "dirty_bandage")) {
                    hasDirtyBandage = true;
                }
            }
            if (hasHoneyBottle && (!hasMoonshine || !hasDirtyBandage)) {
                inv.setResult(null);
            }
            return;
        }

        // Prevent vanilla recipes accidentally accepting custom items where inappropriate (e.g. splint sticks)
        if (result.getType() == Material.POTION && CustomItems.isCustomItem(result, "herbal_tea")) {
            // Checked above
            return;
        }
        // Prevent vanilla honey_block / sugar exploit from moonshine or mash
        if (result.getType() == Material.SUGAR || result.getType() == Material.HONEY_BLOCK) {
            for (ItemStack m : inv.getMatrix()) {
                if (CustomItems.isCustomItem(m, "moonshine") || CustomItems.isCustomItem(m, "fermented_mash")) {
                    inv.setResult(null);
                    return;
                }
            }
        }
        // Prevent decoy_stone being used as snowball in snow blocks
        if (result.getType() == Material.SNOW_BLOCK) {
            for (ItemStack m : inv.getMatrix()) {
                if (CustomItems.isCustomItem(m, "decoy_stone")) {
                    inv.setResult(null);
                    return;
                }
            }
        }
        // Check herbal tea raw potion guard: Paper PotionMeta fallback check
        for (ItemStack m : inv.getMatrix()) {
            if (m != null && m.getType() == Material.POTION && m.getItemMeta() instanceof PotionMeta pm) {
                if (pm.getBasePotionType() == PotionType.WATER && CustomItems.isCustomItem(result, "herbal_tea")
                        && !CustomItems.isCustomItem(m, "boiled_water")) {
                    inv.setResult(null);
                    return;
                }
            }
        }
    }

    @EventHandler
    public void onCraftCustom(CraftItemEvent event) {
        ItemStack result = event.getCurrentItem();
        if (CustomItems.isCustomItem(result, "clean_bandage")) {
            // If sterilized with moonshine, return empty bottle cleanly
            for (ItemStack m : event.getInventory().getMatrix()) {
                if (CustomItems.isCustomItem(m, "moonshine")) {
                    Bukkit.getScheduler().runTask(plugin, () ->
                            event.getWhoClicked().getInventory().addItem(new ItemStack(Material.GLASS_BOTTLE))
                                    .values().forEach(left -> event.getWhoClicked().getWorld().dropItemNaturally(event.getWhoClicked().getLocation(), left))
                    );
                    break;
                }
            }
        }
    }
}
