package cn.disy920.dimparallel_factory.factory.console;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class FactoryDisplayNameTest {
    @Test
    void namesUseOwnerAndFallBackWhenUnknown() {
        assertEquals("Disy920的工厂维度", FactoryDisplayName.describe("Disy920"));
        assertEquals("该玩家的工厂维度", FactoryDisplayName.describe(null));
        assertEquals("该玩家的工厂维度", FactoryDisplayName.describe(""));
    }
}
