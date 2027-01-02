package cn.disy920.dimparallel_factory.factory.performance;

import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.TextColor;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class FactoryHeatNoticeTest {
    private final UUID owner = UUID.randomUUID();
    private final UUID manager = UUID.randomUUID();

    @Test
    void severityAndActionMatchTheCurrentStage() {
        check(FactoryHeat.Stage.WATCH, "负载高", ChatFormatting.YELLOW);
        check(FactoryHeat.Stage.WARN, "负载高，持续超限将限速", ChatFormatting.YELLOW);
        check(FactoryHeat.Stage.HALF, "负载过高，已限速处理", ChatFormatting.GOLD);
        check(FactoryHeat.Stage.LOW, "负载极高，已限速处理", ChatFormatting.RED);
        check(FactoryHeat.Stage.LOCKED, "负载极高，已暂时冻结", ChatFormatting.RED);
    }

    private void check(FactoryHeat.Stage stage, String message, ChatFormatting color) {
        var mine = FactoryHeatControl.notice(stage, owner, owner, "Disy920", "", stage.label);
        assertEquals("检测到你的工厂维度" + message, mine.getString());
        var delegated = FactoryHeatControl.notice(stage, manager, owner, "Disy920", "精炼厂", stage.label);
        assertEquals("检测到Disy920的精炼厂" + message, delegated.getString());
        assertEquals(TextColor.fromLegacyFormat(color), mine.getStyle().getColor());
        assertEquals(mine.getStyle().getColor(), delegated.getStyle().getColor());
    }

    @Test
    void relockNoticeIncludesTheTriggerAndActualDuration() {
        var detail = "试运行连续超过 60 ms 达 5.07 秒，本次 62.50 ms";
        var notice = FactoryHeatControl.notice(FactoryHeat.Stage.LOCKED, owner, owner, "Disy920", "精炼厂", detail);
        assertEquals("检测到你的精炼厂负载极高，已暂时冻结（" + detail + "）", notice.getString());
        assertEquals(TextColor.fromLegacyFormat(ChatFormatting.RED), notice.getStyle().getColor());
    }

    @Test
    void fullSpeedTrialKeepsItsLiveTimer() {
        var progress = "全速试运行 · 连续低于 35 ms：3 / 5 秒";
        var notice = FactoryHeatControl.notice(FactoryHeat.Stage.TEST_FULL, owner, owner, "Disy920", "精炼厂", progress);
        assertEquals("你的精炼厂 · " + progress, notice.getString());
    }
}
