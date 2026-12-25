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
        assertTruePublic(DiceRules.needsVanillaCrit("DIAMOND_SWORD"));
        assertTruePublic(DiceRules.needsVanillaCrit("WOODEN_AXE"));
        assertFalsePublic(DiceRules.needsVanillaCrit("TRIDENT"));
        assertFalsePublic(DiceRules.needsVanillaCrit("IRON_PICKAXE"));
        assertFalsePublic(DiceRules.needsVanillaCrit("MACE"));
    }

    private static void assertTruePublic(boolean v) {
        if (!v) throw new AssertionError("expected true");
    }

    private static void assertFalsePublic(boolean v) {
        if (v) throw new AssertionError("expected false");
    }
}
