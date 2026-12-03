package cn.disy920.dimparallel_factory.client;

import cn.disy920.dimparallel_factory.factory.console.FactoryGuiSnapshot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNull;

public final class FactoryGuiClient {
    private FactoryGuiClient() {}

    public static void open(@NotNull FactoryGuiSnapshot snapshot) {
        var minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return;
        }
        if (minecraft.screen instanceof FactoryPermissionScreen screen && screen.sameTarget(snapshot)) {
            screen.update(snapshot);
        } else {
            minecraft.setScreen(new FactoryPermissionScreen(snapshot, consoleParent(minecraft.screen)));
        }
    }

    static @Nullable FactoryConsoleScreen consoleParent(@Nullable Screen current) {
        if (current instanceof FactoryInvitationScreen popup) {
            return popup.parent;
        }
        if (current instanceof FactoryConsoleScreen console) {
            return console;
        }
        if (current instanceof FactoryPermissionScreen permissions) {
            return permissions.parent;
        }
        if (current instanceof FactoryGroupScreen.DeleteConfirmation confirm) {
            return confirm.groups.parent;
        }
        if (current instanceof FactoryGroupScreen groups) {
            return groups.parent;
        }
        return null;
    }
}
