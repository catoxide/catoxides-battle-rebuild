package example.contentpack.gunsmith.client;

import com.mojang.blaze3d.platform.InputConstants;
import example.contentpack.gunsmith.menu.GunsmithMenus;
import example.contentpack.gunsmith.network.GunsmithOpenPayload;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * 客户端接线：J 键 → 打开请求 → 服务端开菜单 → 原版按 MenuType 构造 {@link GunsmithScreen}。
 *
 * <p>默认键只是默认值，可在原版「控制 → 按键绑定 → 枪械工坊」里改；
 * 不与 TaCZ 的 Z（Refit）抢键。
 */
public final class GunsmithClient {

    public static final KeyMapping OPEN_KEY = new KeyMapping(
            "key.gunsmith_pack.open",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_J,
            "key.categories.gunsmith_pack");

    private GunsmithClient() {
    }

    public static void init(IEventBus modBus) {
        modBus.addListener(RegisterKeyMappingsEvent.class, event -> event.register(OPEN_KEY));
        modBus.addListener(RegisterMenuScreensEvent.class, event ->
                event.register(GunsmithMenus.type(), GunsmithScreen::new));
        GunsmithScreen.registerPanel();
        GunsmithElements.register();

        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> {
            Minecraft minecraft = Minecraft.getInstance();
            while (OPEN_KEY.consumeClick()) {
                if (minecraft.player != null && minecraft.screen == null) {
                    PacketDistributor.sendToServer(GunsmithOpenPayload.key());
                }
            }
        });
    }
}
