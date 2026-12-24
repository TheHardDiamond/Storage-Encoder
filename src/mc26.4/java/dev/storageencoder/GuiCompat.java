package dev.storageencoder;

import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Minecraft 26.4 and its matching Fabric rendering callbacks. */
abstract class GuiCompat extends Screen {
    GuiCompat(Component title) { super(title); }

    abstract void drawPanel(GuiGraphicsExtractor g,int x,int y);

    @Override public final void extractRenderState(GuiGraphicsExtractor g) {
        drawPanel(g,g.mouseX(),g.mouseY());
        super.extractRenderState(g);
    }

    interface Overlay { void draw(GuiGraphicsExtractor g,int x,int y); }

    static void afterExtract(Screen screen,Overlay overlay) {
        ScreenEvents.afterExtract(screen).register((s,g)->overlay.draw(g,g.mouseX(),g.mouseY()));
    }

    static void registerHud(Identifier id,Consumer<GuiGraphicsExtractor> draw) {
        HudElementRegistry.addLast(id,draw::accept);
    }

    static void visible(Button button,boolean show) { button.setVisible(show); }
}
