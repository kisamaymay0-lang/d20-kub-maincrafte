package com.yourserver.adaptation;

import java.util.Objects;

/**
 * Чистая логика чара «Бросок»: что делает удар в зависимости от вида чара
 * (новый/старый), фазы кубика (крутится/выпал и ждёт удара) и того,
 * крит это или нет. Никакого Bukkit-состояния — только решения.
 *
 * <p>Новый «Бросок» ({@code NEW}): кубик крутится <b>только</b> от крит-удара
 * (когда готового броска ещё нет). Готовый бросок тратится <b>любым</b> ударом.
 * Если готовый бросок потрачен крит-ударом, кубик сразу же крутится заново
 * ({@link Action#SPEND_AND_REROLL}). Пока кубик крутится — удары игнорируются.
 *
 * <p>Старый «Бросок old» ({@code OLD}): поведение как было — первый же удар
 * запускает прокрутку, второй удар тратит результат.
 */
final class DiceRules {
    enum Variant { NEW, OLD }

    enum Phase { ROLLING, READY }

    enum Action { IGNORE, START_ROLL, SPEND, SPEND_AND_REROLL }

    private DiceRules() {
    }

    /** Вид чара по чистой (без цветов) строке лора, {@code null} — не «Бросок». */
    static Variant variantOfLine(String cleanLine) {
        if (cleanLine == null) return null;
        String line = cleanLine.trim();
        if (line.equals("Бросок I") || line.equals("Бросок")) return Variant.NEW;
        if (line.equals("Бросок old")) return Variant.OLD;
        return null;
    }

    /**
     * @param phase фаза кубика у игрока; {@code null} — кубика нет
     * @param crit  удар крит-ударом в ванильном смысле (падение + полный заряд атаки)
     */
    static Action onHit(Variant variant, Phase phase, boolean crit) {
        Objects.requireNonNull(variant, "variant");
        if (variant == Variant.OLD) {
            return phase == Phase.READY ? Action.SPEND : Action.START_ROLL;
        }
        // NEW: крутим только с крита, тратим любым ударом, крит-трата — сразу заново.
        if (phase == Phase.ROLLING) return Action.IGNORE;
        if (phase == Phase.READY) return crit ? Action.SPEND_AND_REROLL : Action.SPEND;
        return crit ? Action.START_ROLL : Action.IGNORE;
    }

    /**
     * Нужен ли оружию настоящий ванильный крит: меч и топор — да (падение +
     * полный заряд). Любое другое оружие новым броском считается критом
     * при любом ударе.
     */
    static boolean needsVanillaCrit(String materialName) {
        return materialName.endsWith("_SWORD") || materialName.endsWith("_AXE");
    }

    /** Множитель урона по выпавшему числу (тот же стол эффектов, что раньше). */
    static double multiplier(int roll) {
        if (roll <= 5) return 0.5;
        if (roll <= 9) return 0.75;
        if (roll <= 13) return 1.5;
        if (roll <= 17) return 2.0;
        if (roll <= 19) return 2.5;
        return 4.0;
    }

    /** Очки удачи за сырую кость: только 1–5 дают +1 очко, остальное пусто. */
    static int luckGain(int rawRoll) {
        return rawRoll <= 5 ? 1 : 0;
    }

    /** Верхняя грань куба по оружию: булава 1–6, топор 1–12, всё остальное 1–20. */
    static int maxFace(String materialName) {
        if (materialName.equals("MACE")) return 6;
        if (materialName.endsWith("_AXE")) return 12;
        return 20;
    }

    /** Итоговое число с пулом удачи (пул не тратится, значение не выше грани оружия). */
    static int effectiveRoll(int rawRoll, int luck, int maxFace) {
        return Math.clamp(rawRoll + luck, 1, maxFace);
    }

    /**
     * Сколько кубов крутить в следующий раз после траты готового броска.
     * Комбо только у меча и топора, максимум 4 куба: 1 → 2 → 3 → 4 → снова 1.
     * Трата не-критом или любое попадание другим оружием цепочку не наращивает.
     */
    static int diceForNextRoll(int rolledDice, boolean spentByCrit, boolean critWeapon) {
        if (!critWeapon || !spentByCrit) return 1;
        return rolledDice >= 4 ? 1 : rolledDice + 1;
    }

    /** Задержка эхо-куба от траты: каждый следующий +0.4 секунды (второй +0.4, третий +0.8, …). */
    static long echoDelayTicks(int dieIndex) {
        return 8L * Math.max(0, dieIndex);
    }
}
