package com.yourserver.adaptation;

import com.yourserver.adaptation.DiceRules.Action;
import com.yourserver.adaptation.DiceRules.Phase;
import com.yourserver.adaptation.DiceRules.Variant;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Новый «Бросок»: крутка только с крита, трата любым ударом, крит-трата — заново. Старый — как было. */
final class DiceRulesTest {

    @Test
    void новыйБросокКритическийВидЛора() {
        assertEquals(Variant.NEW, DiceRules.variantOfLine("Бросок I"));
        assertEquals(Variant.NEW, DiceRules.variantOfLine("Бросок"));
        assertEquals(Variant.OLD, DiceRules.variantOfLine("Бросок old"));
        assertNull(DiceRules.variantOfLine("Бросок II"));
        assertNull(DiceRules.variantOfLine("Адаптация"));
        assertNull(DiceRules.variantOfLine(null));
    }

    @Test
    void новыйБросокКубикКрутитсяТолькоСКриту() {
        assertEquals(Action.START_ROLL, DiceRules.onHit(Variant.NEW, null, true));
        assertEquals(Action.IGNORE, DiceRules.onHit(Variant.NEW, null, false));
    }

    @Test
    void новыйБросокВоВремяКруткиУдарыИгнорируются() {
        assertEquals(Action.IGNORE, DiceRules.onHit(Variant.NEW, Phase.ROLLING, true));
        assertEquals(Action.IGNORE, DiceRules.onHit(Variant.NEW, Phase.ROLLING, false));
    }

    @Test
    void новыйБросокГотовыйТратитсяЛюбымУдаром() {
        assertEquals(Action.SPEND, DiceRules.onHit(Variant.NEW, Phase.READY, false));
        // Трата критом — кубик сразу заново.
        assertEquals(Action.SPEND_AND_REROLL, DiceRules.onHit(Variant.NEW, Phase.READY, true));
    }

    @Test
    void старыйБросокБезИзменений() {
        // Первый удар (любой) запускает прокрутку, повторный во время прокрутки — заново,
        // готовый тратится любым ударом без автоперезапуска.
        assertEquals(Action.START_ROLL, DiceRules.onHit(Variant.OLD, null, false));
        assertEquals(Action.START_ROLL, DiceRules.onHit(Variant.OLD, null, true));
        assertEquals(Action.START_ROLL, DiceRules.onHit(Variant.OLD, Phase.ROLLING, false));
        assertEquals(Action.SPEND, DiceRules.onHit(Variant.OLD, Phase.READY, false));
        assertEquals(Action.SPEND, DiceRules.onHit(Variant.OLD, Phase.READY, true));
    }

    @Test
    void мечИТопорНуждаетсяВВанильномКритеОстальноеНет() {
        assertTrue(DiceRules.needsVanillaCrit("DIAMOND_SWORD"));
        assertTrue(DiceRules.needsVanillaCrit("WOODEN_AXE"));
        assertTrue(DiceRules.needsVanillaCrit("NETHERITE_SWORD"));
        assertFalse(DiceRules.needsVanillaCrit("TRIDENT"));
        assertFalse(DiceRules.needsVanillaCrit("IRON_PICKAXE"));
        assertFalse(DiceRules.needsVanillaCrit("MACE"));
    }

    @Test
    void множителиИУдача() {
        assertEquals(0.5, DiceRules.multiplier(5));
        assertEquals(0.75, DiceRules.multiplier(9));
        assertEquals(1.5, DiceRules.multiplier(13));
        assertEquals(2.0, DiceRules.multiplier(17));
        assertEquals(2.5, DiceRules.multiplier(19));
        assertEquals(4.0, DiceRules.multiplier(20));
        assertEquals(1, DiceRules.luckGain(1));
        assertEquals(1, DiceRules.luckGain(5));
        assertEquals(0, DiceRules.luckGain(6));
        assertEquals(0, DiceRules.luckGain(10));
        assertEquals(0, DiceRules.luckGain(11));
        assertEquals(0, DiceRules.luckGain(20));
        assertEquals(5, DiceRules.effectiveRoll(3, 2, 20));
        assertEquals(20, DiceRules.effectiveRoll(19, 5, 20));
        assertEquals(1, DiceRules.effectiveRoll(1, 0, 20));
        assertEquals(6, DiceRules.maxFace("MACE"));
        assertEquals(12, DiceRules.maxFace("DIAMOND_AXE"));
        assertEquals(20, DiceRules.maxFace("DIAMOND_SWORD"));
        assertEquals(20, DiceRules.maxFace("TRIDENT"));
        assertEquals(6, DiceRules.effectiveRoll(6, 3, 6));
        assertEquals(12, DiceRules.effectiveRoll(11, 5, 12));
    }

    @Test
    void комбоКубыРастутТолькоУМечаИТопора() {
        assertEquals(2, DiceRules.diceForNextRoll(1, true, true));
        assertEquals(3, DiceRules.diceForNextRoll(2, true, true));
        assertEquals(4, DiceRules.diceForNextRoll(3, true, true));
        assertEquals(1, DiceRules.diceForNextRoll(4, true, true), "после четырёх кубов — снова один");
        assertEquals(1, DiceRules.diceForNextRoll(2, false, true));
        assertEquals(1, DiceRules.diceForNextRoll(1, true, false));
        assertEquals(0, DiceRules.echoDelayTicks(0));
        assertEquals(8, DiceRules.echoDelayTicks(1));
        assertEquals(16, DiceRules.echoDelayTicks(2));
        assertEquals(24, DiceRules.echoDelayTicks(3));
    }
}
