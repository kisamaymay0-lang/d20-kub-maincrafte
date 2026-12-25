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
}
