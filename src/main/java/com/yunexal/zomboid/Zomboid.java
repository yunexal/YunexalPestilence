package com.yunexal.zomboid;

import com.yunexal.zomboid.acoustics.ArmorAcousticsManager;
import com.yunexal.zomboid.acoustics.NoiseBus;
import com.yunexal.zomboid.anatomy.BodyHealthManager;
import com.yunexal.zomboid.blocks.BarricadeManager;
import com.yunexal.zomboid.blocks.BlockRuleManager;
import com.yunexal.zomboid.blocks.PortalBlocker;
import com.yunexal.zomboid.combat.CombatTagManager;
import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.events.MetaEventsManager;
import com.yunexal.zomboid.items.CustomItems;
import com.yunexal.zomboid.items.RecipeManager;
import com.yunexal.zomboid.medical.MedicalManager;
import com.yunexal.zomboid.physiology.PhysiologyManager;
import com.yunexal.zomboid.reanimation.ReanimationManager;
import com.yunexal.zomboid.rpg.SkillAndProfessionManager;
import com.yunexal.zomboid.squad.SquadManager;
import com.yunexal.zomboid.state.PlayerSurvivalState;
import com.yunexal.zomboid.state.StateManager;
import com.yunexal.zomboid.storage.DatabaseManager;
import com.yunexal.zomboid.survival.TacticalAndWorldDetailManager;
import com.yunexal.zomboid.temperature.TemperatureManager;
import com.yunexal.zomboid.thirst.ThirstManager;
import com.yunexal.zomboid.ui.CraftGuideGUI;
import com.yunexal.zomboid.ui.HudManager;
import com.yunexal.zomboid.ui.ZomboidPlaceholderExpansion;
import com.yunexal.zomboid.voice.MicEnforcer;
import com.yunexal.zomboid.voice.VoiceChatHook;
import com.yunexal.zomboid.zombies.ZombieArchetype;
import com.yunexal.zomboid.zombies.ZombieDirector;
import com.yunexal.zomboid.zombies.ZombieHordeAndSensoryManager;
import com.yunexal.zomboid.world.LootChestManager;
import com.yunexal.zomboid.world.MedievalWorldGenerator;
import com.yunexal.zomboid.world.SpawnLobbyManager;
import de.maxhenkel.voicechat.api.BukkitVoicechatService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

public class Zomboid extends JavaPlugin implements TabExecutor {

    private static Zomboid instance;

    private ZomboidConfig cfg;
    private DatabaseManager db;
    private StateManager stateManager;
    private RecipeManager recipeManager;
    private NoiseBus noiseBus;
    private VoiceChatHook voiceChatHook;
    private MicEnforcer micEnforcer;
    private MedicalManager medicalManager;
    private ThirstManager thirstManager;
    private TemperatureManager temperatureManager;
    private BarricadeManager barricadeManager;
    private BlockRuleManager blockRuleManager;
    private ZombieDirector zombieDirector;
    private ReanimationManager reanimationManager;
    private CombatTagManager combatTagManager;
    private LootChestManager lootChestManager;
    private MedievalWorldGenerator worldGenerator;
    private MetaEventsManager metaEventsManager;
    private HudManager hudManager;
    private CraftGuideGUI craftGuideGUI;
    private SquadManager squadManager;
    private SpawnLobbyManager spawnLobbyManager;
    private BodyHealthManager bodyHealthManager;
    private PhysiologyManager physiologyManager;
    private SkillAndProfessionManager skillManager;
    private TacticalAndWorldDetailManager tacticalManager;
    private ZombieHordeAndSensoryManager hordeSensoryManager;

    public static Zomboid getInstance() {
        return instance;
    }

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        this.cfg = new ZomboidConfig(getConfig());

        CustomItems.init(this);
        this.db = new DatabaseManager(getDataFolder(), getLogger());
        this.db.init();

        this.stateManager = new StateManager(db);
        this.stateManager.loadOnlinePlayers();

        this.recipeManager = new RecipeManager(this);
        this.recipeManager.registerAll();

        this.noiseBus = new NoiseBus(stateManager);
        this.voiceChatHook = new VoiceChatHook(cfg, noiseBus);
        this.micEnforcer = new MicEnforcer(cfg, noiseBus, stateManager);
        ArmorAcousticsManager acousticsManager = new ArmorAcousticsManager(this, cfg, noiseBus, stateManager);

        this.medicalManager = new MedicalManager(cfg, stateManager, noiseBus);
        this.thirstManager = new ThirstManager(cfg, stateManager);
        this.temperatureManager = new TemperatureManager(cfg, stateManager, noiseBus);

        this.barricadeManager = new BarricadeManager(this, cfg, db, noiseBus, stateManager);
        this.barricadeManager.loadFromDb();

        this.blockRuleManager = new BlockRuleManager(cfg, noiseBus, stateManager);
        this.zombieDirector = new ZombieDirector(this, cfg, stateManager, noiseBus, barricadeManager);
        this.reanimationManager = new ReanimationManager(this, stateManager, db);
        this.reanimationManager.loadFromDb();

        this.combatTagManager = new CombatTagManager(cfg, stateManager, reanimationManager);
        this.lootChestManager = new LootChestManager(cfg, db, stateManager);
        this.lootChestManager.loadFromDb();

        this.worldGenerator = new MedievalWorldGenerator(this, cfg, db, lootChestManager, barricadeManager);
        this.metaEventsManager = new MetaEventsManager(cfg, noiseBus, zombieDirector, lootChestManager);
        this.hudManager = new HudManager(stateManager);
        this.craftGuideGUI = new CraftGuideGUI(recipeManager);

        this.squadManager = new SquadManager(this, cfg, stateManager, noiseBus);
        this.barricadeManager.setSquadManager(squadManager);
        this.spawnLobbyManager = new SpawnLobbyManager(this, cfg, stateManager, squadManager, craftGuideGUI, db);
        this.spawnLobbyManager.init();

        this.bodyHealthManager = new BodyHealthManager(this, cfg, stateManager, noiseBus);
        this.physiologyManager = new PhysiologyManager(this, cfg, stateManager, noiseBus);
        this.skillManager = new SkillAndProfessionManager(this, cfg, stateManager);
        this.tacticalManager = new TacticalAndWorldDetailManager(this, cfg, stateManager, noiseBus, barricadeManager);
        this.hordeSensoryManager = new ZombieHordeAndSensoryManager(this, cfg, stateManager, noiseBus, zombieDirector);

        // Simple Voice Chat registration (gracefully skipped if plugin absent)
        BukkitVoicechatService voiceService = getServer().getServicesManager().load(BukkitVoicechatService.class);
        if (voiceService != null) {
            voiceService.registerPlugin(voiceChatHook);
            getLogger().info("Zomboid VoiceChatHook успішно зареєстровано в Simple Voice Chat!");
        } else {
            getLogger().warning("Simple Voice Chat не знайдено — працює режим текстового шуму.");
        }

        // PlaceholderAPI registration
        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new ZomboidPlaceholderExpansion(stateManager, squadManager, getPluginMeta().getVersion()).register();
            getLogger().info("Зареєстровано розширення PlaceholderAPI (%zomboid_*%).");
        }

        // Register listeners
        var pm = getServer().getPluginManager();
        pm.registerEvents(stateManager, this);
        pm.registerEvents(recipeManager, this);
        pm.registerEvents(acousticsManager, this);
        pm.registerEvents(micEnforcer, this);
        pm.registerEvents(medicalManager, this);
        pm.registerEvents(thirstManager, this);
        pm.registerEvents(barricadeManager, this);
        pm.registerEvents(blockRuleManager, this);
        pm.registerEvents(new PortalBlocker(), this);
        pm.registerEvents(zombieDirector, this);
        pm.registerEvents(reanimationManager, this);
        pm.registerEvents(combatTagManager, this);
        pm.registerEvents(lootChestManager, this);
        pm.registerEvents(craftGuideGUI, this);
        pm.registerEvents(squadManager, this);
        pm.registerEvents(spawnLobbyManager, this);
        pm.registerEvents(bodyHealthManager, this);
        pm.registerEvents(physiologyManager, this);
        pm.registerEvents(skillManager, this);
        pm.registerEvents(tacticalManager, this);
        pm.registerEvents(hordeSensoryManager, this);

        // Tasks
        medicalManager.runTaskTimer(this, 20L, 20L);
        thirstManager.runTaskTimer(this, 20L, 20L);
        temperatureManager.runTaskTimer(this, 40L, 20L);
        hudManager.runTaskTimer(this, 20L, 15L);
        micEnforcer.runTaskTimer(this, 60L, 40L);
        zombieDirector.runTaskTimer(this, 40L, 10L);
        metaEventsManager.runTaskTimer(this, 1200L, 40L);
        squadManager.runTaskTimer(this, 20L, 20L);
        bodyHealthManager.runTaskTimer(this, 20L, 20L);
        physiologyManager.runTaskTimer(this, 20L, 20L);
        tacticalManager.runTaskTimer(this, 40L, 40L);
        hordeSensoryManager.runTaskTimer(this, 30L, 20L);
        stateManager.runTaskTimerAsynchronously(this, 600L, 600L);

        // WorldBorder setup & procedural medieval POI initialization
        applyWorldBorderAndPois();
        zombieDirector.sweepBlockedMobs(Bukkit.getWorld(cfg.worldName));

        // Register commands
        for (String cmdName : List.of("zomboid", "craftguide", "shout", "whisper")) {
            PluginCommand cmd = getCommand(cmdName);
            if (cmd != null) {
                cmd.setExecutor(this);
                cmd.setTabCompleter(this);
            }
        }
        for (String cmdName : List.of("squad", "p")) {
            PluginCommand cmd = getCommand(cmdName);
            if (cmd != null) {
                cmd.setExecutor(squadManager);
                cmd.setTabCompleter(squadManager);
            }
        }
        for (String cmdName : List.of("spawn", "rtp")) {
            PluginCommand cmd = getCommand(cmdName);
            if (cmd != null) {
                cmd.setExecutor(spawnLobbyManager);
                cmd.setTabCompleter(spawnLobbyManager);
            }
        }
        PluginCommand healthCmd = getCommand("health");
        if (healthCmd != null) {
            healthCmd.setExecutor(bodyHealthManager);
            healthCmd.setTabCompleter(bodyHealthManager);
        }
        PluginCommand skillsCmd = getCommand("skills");
        if (skillsCmd != null) {
            skillsCmd.setExecutor(skillManager);
            skillsCmd.setTabCompleter(skillManager);
        }

        getLogger().info("Zomboid Core v" + getPluginMeta().getVersion() + " успішно активовано!");
    }

    private void applyWorldBorderAndPois() {
        World world = Bukkit.getWorld(cfg.worldName);
        if (world == null) return;
        WorldBorder border = world.getWorldBorder();
        border.setCenter(cfg.borderCenterX, cfg.borderCenterZ);
        border.setSize(cfg.borderDiameter);
        getLogger().info("WorldBorder для '" + cfg.worldName + "' встановлено: " + (int) cfg.borderDiameter + "x" + (int) cfg.borderDiameter);

        Bukkit.getScheduler().runTaskLater(this, () -> worldGenerator.initAndScheduleIfFresh(), 60L);
    }

    @Override
    public void onDisable() {
        if (spawnLobbyManager != null) {
            spawnLobbyManager.shutdown();
        }
        if (stateManager != null) {
            stateManager.saveAndFlushAll();
        }
        if (db != null) {
            db.close();
        }
        getLogger().info("Zomboid Core зупинено.");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Команда доступна лише для гравців.");
            return true;
        }

        String name = command.getName().toLowerCase();
        if (name.equals("craftguide")) {
            craftGuideGUI.open(player);
            return true;
        }
        if (name.equals("shout") || name.equals("whisper")) {
            if (args.length == 0) {
                player.sendMessage(Component.text("Використання: /" + name + " <повідомлення>", NamedTextColor.YELLOW));
                return true;
            }
            String msg = String.join(" ", args);
            if (name.equals("shout")) micEnforcer.sendShout(player, msg);
            else micEnforcer.sendWhisper(player, msg);
            return true;
        }

        PlayerSurvivalState st = stateManager.get(player);
        if (args.length == 0 || args[0].equalsIgnoreCase("status")) {
            player.sendMessage(Component.text("--- Стан виживання Zomboid ---", NamedTextColor.GOLD));
            player.sendMessage(Component.text("Днів прожито: ", NamedTextColor.GRAY).append(Component.text(st.daysSurvived, NamedTextColor.WHITE))
                    .append(Component.text(" | Вбито мерців: ", NamedTextColor.GRAY)).append(Component.text(st.zombiesKilled, NamedTextColor.RED)));
            player.sendMessage(Component.text("Спрага: ", NamedTextColor.GRAY).append(Component.text((int) st.thirst + "%", st.thirst < 30 ? NamedTextColor.RED : NamedTextColor.AQUA))
                    .append(Component.text(" | Тепло: ", NamedTextColor.GRAY)).append(Component.text((int) st.temperature + "%", st.temperature < 25 ? NamedTextColor.AQUA : NamedTextColor.GOLD)));
            player.sendMessage(Component.text("Кровотеча: ", NamedTextColor.GRAY).append(Component.text(st.bleeding ? "АКТИВНА" : "Немає", st.bleeding ? NamedTextColor.RED : NamedTextColor.GREEN)));
            player.sendMessage(Component.text("Кінцівки: ", NamedTextColor.GRAY).append(Component.text(st.fracture ? (st.splintRecoverySeconds > 0 ? "Шина (" + st.splintRecoverySeconds + "с)" : "ПЕРЕЛОМ") : "Цілі", st.fracture ? NamedTextColor.RED : NamedTextColor.GREEN)));
            player.sendMessage(Component.text("Інфекція: ", NamedTextColor.GRAY).append(Component.text(st.plagueStage == 0 ? "Чиста кров" : "ФАЗА " + st.plagueStage + "/4", st.plagueStage > 0 ? NamedTextColor.DARK_RED : NamedTextColor.GREEN)));
            player.sendMessage(Component.text("Паніка: ", NamedTextColor.GRAY).append(Component.text(st.panicLevel + "%", st.panicLevel > 50 ? NamedTextColor.RED : NamedTextColor.YELLOW)));
            return true;
        }

        if (args[0].equalsIgnoreCase("hud")) {
            st.hudEnabled = !st.hudEnabled;
            player.sendMessage(Component.text("HUD ActionBar: " + (st.hudEnabled ? "УВІМКНЕНО" : "ВИМКНЕНО"), NamedTextColor.YELLOW));
            return true;
        }

        if (args[0].equalsIgnoreCase("recipes") || args[0].equalsIgnoreCase("craft")) {
            craftGuideGUI.open(player);
            return true;
        }

        if (player.hasPermission("zomboid.admin") && args[0].equalsIgnoreCase("admin") && args.length > 1) {
            return handleAdmin(player, st, args);
        }

        player.sendMessage(Component.text("Використання: /zomboid [status|hud|recipes] або /craftguide", NamedTextColor.YELLOW));
        return true;
    }

    private boolean handleAdmin(Player player, PlayerSurvivalState st, String[] args) {
        switch (args[1].toLowerCase()) {
            case "event" -> {
                metaEventsManager.triggerRandomMetaEvent();
                player.sendMessage(Component.text("[Admin] Запущено випадкову мета-подію.", NamedTextColor.GOLD));
            }
            case "caravan" -> {
                metaEventsManager.triggerOverturnedCaravanEvent(player.getWorld(), player.getLocation());
                player.sendMessage(Component.text("[Admin] Викликано розбитий обоз Ордену.", NamedTextColor.GOLD));
            }
            case "infect" -> {
                st.plagueStage = 1;
                st.plagueTimer = 0;
                player.sendMessage(Component.text("[Admin] Заражено укусом (Фаза 1).", NamedTextColor.RED));
            }
            case "heal" -> {
                st.bleeding = false;
                st.bleedingSeverity = 0;
                st.dirtyBandageTimer = 0;
                st.pendingInfectionRisk = 0;
                st.fracture = false;
                st.splintRecoverySeconds = 0;
                st.plagueStage = 0;
                st.plagueTimer = 0;
                st.panicLevel = 0;
                st.thirst = 100.0;
                st.temperature = 65.0;
                player.setHealth(20.0);
                player.sendMessage(Component.text("[Admin] Повне зцілення.", NamedTextColor.GREEN));
            }
            case "items" -> {
                player.getInventory().addItem(
                        CustomItems.createCleanBandage(), CustomItems.createDirtyBandage(),
                        CustomItems.createSplint(), CustomItems.createSurgicalNeedle(),
                        CustomItems.createWhetstone(), CustomItems.createPurifiedCharcoal(),
                        CustomItems.createPainkillerTincture(), CustomItems.createSoapBar(),
                        CustomItems.createSmokedMeat(), CustomItems.createLockpick(),
                        CustomItems.createMedicalManual(), CustomItems.createBoiledWater(),
                        CustomItems.createHerbalPoultice(), CustomItems.createHerbalTea(),
                        CustomItems.createMoonshine(), CustomItems.createDecoyStone(),
                        CustomItems.createCrowbar(), CustomItems.createWoodenStakes(),
                        CustomItems.createIronScrap()
                );
                player.sendMessage(Component.text("[Admin] Видано всі предмети Zomboid.", NamedTextColor.GOLD));
            }
            case "spawnmob" -> {
                ZombieArchetype type = ZombieArchetype.SHAMBLER;
                if (args.length > 2) {
                    try {
                        type = ZombieArchetype.valueOf(args[2].toUpperCase());
                    } catch (IllegalArgumentException ignored) {
                    }
                }
                Location loc = player.getLocation().add(player.getLocation().getDirection().multiply(4));
                zombieDirector.spawnArchetype(loc, type);
                player.sendMessage(Component.text("[Admin] Заспавнено зараженого: " + type.displayName, NamedTextColor.GREEN));
            }
            case "genpois" -> {
                int queued = worldGenerator.regeneratePlan(player.getWorld());
                player.sendMessage(Component.text("[Admin] Заплановано генерацію POI/доріг: " + queued + " завдань.", NamedTextColor.AQUA));
            }
            default -> player.sendMessage(Component.text("[Admin] Команди: event | caravan | infect | heal | items | spawnmob <type> | genpois", NamedTextColor.YELLOW));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!command.getName().equalsIgnoreCase("zomboid")) return List.of();
        if (args.length == 1) {
            List<String> base = new java.util.ArrayList<>(List.of("status", "hud", "recipes"));
            if (sender.hasPermission("zomboid.admin")) base.add("admin");
            return base;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("admin") && sender.hasPermission("zomboid.admin")) {
            return List.of("event", "caravan", "infect", "heal", "items", "spawnmob", "genpois");
        }
        if (args.length == 3 && args[1].equalsIgnoreCase("spawnmob") && sender.hasPermission("zomboid.admin")) {
            List<String> types = new java.util.ArrayList<>();
            for (ZombieArchetype za : ZombieArchetype.values()) {
                types.add(za.name());
            }
            return types;
        }
        return List.of();
    }
}
