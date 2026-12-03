package cn.disy920.dimparallel_factory.client;

import cn.disy920.dimparallel_factory.factory.console.FactoryGuiSnapshot.Entry;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class FactoryPermissionLabelTest {
    private static void check(Component label, String text, ChatFormatting color) {
        assertEquals(text, label.getString());
        assertEquals(TextColor.fromLegacyFormat(color), label.getStyle().getColor());
    }

    @Test
    void groupButtonsShowAllThreeColors() {
        check(FactoryPermissionScreen.ruleLabel(null), "继承", ChatFormatting.AQUA);
        check(FactoryPermissionScreen.ruleLabel(true), "许可", ChatFormatting.GREEN);
        check(FactoryPermissionScreen.ruleLabel(false), "拒绝", ChatFormatting.RED);
    }

    @Test
    void publicAndPlayerButtonsDistinguishAnOverrideFromAnInheritedResult() {
        var publicDeny = new Entry("door", false, "PUBLIC");
        check(FactoryPermissionScreen.effectiveLabel(publicDeny, true), "拒绝", ChatFormatting.RED);
        check(FactoryPermissionScreen.effectiveLabel(publicDeny, false), "默认（拒绝）", ChatFormatting.AQUA);
        check(FactoryPermissionScreen.effectiveLabel(new Entry("door", true, "EXPLICIT"), false), "许可", ChatFormatting.GREEN);
        check(FactoryPermissionScreen.effectiveLabel(new Entry("door", true, "GROUP"), false), "组内许可", ChatFormatting.AQUA);
        check(FactoryPermissionScreen.effectiveLabel(new Entry("door", false, "GROUP"), false), "组内拒绝", ChatFormatting.AQUA);
    }
}
