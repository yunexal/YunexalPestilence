package com.yunexal.zomboid.zombies;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;

/**
 * 16-Archetype Medieval Undead Taxonomy of the Fallen Kingdom of Vallengard.
 */
public enum ZombieArchetype {

    SHAMBLER(
            "Чумний Блукач",
            "Виснажений міщанин, уражений Сірою Моровицею",
            26.0, 0.19, 0.20, 4.0,
            Color.fromRGB(90, 80, 65),
            1.0, 0, false,
            NamedTextColor.GRAY
    ),
    RUNNER(
            "Скажений Гонець",
            "Свіжозаражений вісник у гарячковому божевіллі",
            18.0, 0.33, 0.10, 5.0,
            Color.fromRGB(130, 35, 35),
            1.2, 5, false,
            NamedTextColor.RED
    ),
    BLOATER(
            "Чумний Гнояк",
            "Роздуте від трупного газу тіло, готове вибухнути гноєм",
            40.0, 0.16, 0.65, 5.5,
            Color.fromRGB(70, 115, 50),
            1.3, 20, false,
            NamedTextColor.DARK_GREEN
    ),
    ARMORED(
            "Закутий Ратник",
            "Піхотинець гарнізону у пощербленій кольчузі та сталі",
            48.0, 0.18, 0.80, 6.5,
            null,
            1.5, 5, false,
            NamedTextColor.WHITE
    ),
    SCREAMER(
            "Вісник Мору",
            "Осліплий дзвонар Ордену, чий крик скликає орду",
            22.0, 0.25, 0.20, 4.0,
            Color.fromRGB(35, 30, 45),
            0.8, 8, false,
            NamedTextColor.LIGHT_PURPLE
    ),
    CRAWLER(
            "Повзучий Каліка",
            "Понівечений мрець із перебитими ногами, що хапає за гомілки",
            16.0, 0.14, 0.45, 4.5,
            Color.fromRGB(75, 55, 45),
            0.5, 12, false,
            NamedTextColor.GOLD
    ),
    PLAGUE_DOCTOR(
            "Полеглий Чумний Лікар",
            "Алхімік лазарету в просоченому травами чорному вбранні",
            32.0, 0.22, 0.35, 5.0,
            Color.fromRGB(20, 22, 25),
            1.0, 18, false,
            NamedTextColor.DARK_AQUA
    ),
    INQUISITOR(
            "Спотворений Інквізитор",
            "Фанатик очищення вогнем зі смолоскипом у руці",
            36.0, 0.23, 0.45, 6.0,
            Color.fromRGB(145, 25, 15),
            2.2, 6, false,
            NamedTextColor.GOLD
    ),
    BUTCHER(
            "Скажений Різник",
            "М'ясник торгових рядів із закривавленим тесаком",
            42.0, 0.21, 0.55, 7.5,
            Color.fromRGB(115, 20, 20),
            1.8, 10, false,
            NamedTextColor.DARK_RED
    ),
    MINER(
            "Шахтар Копалень",
            "Загиблий рудокоп Західних штолень із важким кайлом",
            38.0, 0.20, 0.50, 6.5,
            Color.fromRGB(60, 62, 68),
            3.0, 4, false,
            NamedTextColor.YELLOW
    ),
    STALKER(
            "Нічний Ловець",
            "Швидкий нічний хижак, що полює на запах крові й стрибає з темряви",
            28.0, 0.35, 0.25, 6.5,
            Color.fromRGB(18, 18, 30),
            1.3, 15, true,
            NamedTextColor.DARK_PURPLE
    ),
    ROYAL_GUARD(
            "Королівський Гвардієць",
            "Елітний оборонець Столиці зі щитом та гартованим мечем",
            58.0, 0.20, 0.85, 7.5,
            Color.fromRGB(25, 50, 120),
            1.6, 8, true,
            NamedTextColor.AQUA
    ),
    SPITTER(
            "Жовчний Плювальник",
            "Мутований мрець, що плює їдким отруйним слизом здалеку",
            26.0, 0.21, 0.25, 4.5,
            Color.fromRGB(95, 165, 35),
            1.0, 22, false,
            NamedTextColor.GREEN
    ),
    NECRO_PRIEST(
            "Осквернений Абат",
            "Темний проповідник мору, чия молитва посилює мерців навколо",
            44.0, 0.20, 0.50, 5.5,
            Color.fromRGB(65, 20, 85),
            1.0, 16, true,
            NamedTextColor.LIGHT_PURPLE
    ),
    EXECUTIONER(
            "Королівський Кат",
            "Важкий міні-бос ешафоту з дворучною сокирою, що пробиває блок",
            85.0, 0.19, 0.92, 10.5,
            Color.fromRGB(40, 15, 15),
            3.5, 12, true,
            NamedTextColor.DARK_RED
    ),
    FALLEN_KING(
            "Полеглий Володар Валленгарду",
            "Проклятий монарх Королівської Цитаделі у незеритово-золотих латах",
            140.0, 0.22, 0.96, 12.0,
            Color.fromRGB(180, 135, 25),
            4.0, 25, true,
            NamedTextColor.GOLD
    );

    public final String displayName;
    public final String subtitle;
    public final double maxHealth;
    public final double moveSpeed;
    public final double knockbackResistance;
    public final double attackDamage;
    public final Color leatherColor;
    public final double barricadeBashMultiplier;
    public final int infectionBonus;
    public final boolean elite;
    public final NamedTextColor nameColor;

    ZombieArchetype(String displayName,
                    String subtitle,
                    double maxHealth,
                    double moveSpeed,
                    double knockbackResistance,
                    double attackDamage,
                    Color leatherColor,
                    double barricadeBashMultiplier,
                    int infectionBonus,
                    boolean elite,
                    NamedTextColor nameColor) {
        this.displayName = displayName;
        this.subtitle = subtitle;
        this.maxHealth = maxHealth;
        this.moveSpeed = moveSpeed;
        this.knockbackResistance = knockbackResistance;
        this.attackDamage = attackDamage;
        this.leatherColor = leatherColor;
        this.barricadeBashMultiplier = barricadeBashMultiplier;
        this.infectionBonus = infectionBonus;
        this.elite = elite;
        this.nameColor = nameColor;
    }
}
