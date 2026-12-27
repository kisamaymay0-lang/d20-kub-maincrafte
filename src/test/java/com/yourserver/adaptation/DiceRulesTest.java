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
    void граниКубаПоОружию() {
        assertEquals(6, DiceRules.maxFace("MACE"));
        assertEquals(12, DiceRules.maxFace("DIAMOND_AXE"));
        assertEquals(20, DiceRules.maxFace("DIAMOND_SWORD"));
        assertEquals(20, DiceRules.maxFace("TRIDENT"));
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
