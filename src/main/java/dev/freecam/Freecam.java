package dev.freecam;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.UUID;

public class Freecam implements ClientModInitializer {
    private static final int BODY_ID = -73001;

    private static ArmorStand camera; // null while freecam is off
    private static LocalPlayer owner;
    private ClientLevel world;
    private RemotePlayer body;
    private ClientInput savedInput;
    private CameraType savedView;
    private Vec3 velocity = Vec3.ZERO;
    private double speed = 0.6;
    private KeyMapping toggle, faster, slower;

    public static boolean redirectTurn(Entity entity, double yaw, double pitch) {
        if (camera == null || entity != owner) return false;
        camera.turn(yaw, pitch);
        camera.yHeadRot = camera.getYRot();
        camera.yHeadRotO = camera.getYRot();
        return true;
    }

    @Override
    public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("freecam", "main"));
        toggle = key("toggle", GLFW.GLFW_KEY_F6, category);
        faster = key("faster", GLFW.GLFW_KEY_EQUAL, category);
        slower = key("slower", GLFW.GLFW_KEY_MINUS, category);

        ClientTickEvents.START_CLIENT_TICK.register(this::blockActions);
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private static KeyMapping key(String name, int code, KeyMapping.Category category) {
        return KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.freecam." + name, InputConstants.Type.KEYSYM, code, category));
    }

    // Freecam is for looking only: no hitting, placing or dropping from the camera
    private void blockActions(Minecraft client) {
        if (camera == null) return;
        KeyMapping[] blocked = {client.options.keyAttack, client.options.keyUse, client.options.keyPickItem,
                client.options.keyDrop, client.options.keySwapOffhand};
        for (KeyMapping k : blocked) {
            while (k.consumeClick()) { }
            k.setDown(false);
        }
    }

    private void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (camera != null && (player != owner || client.level != world || !player.isAlive())) {
            stop(client, "Freecam off");
        }
        if (player == null || client.level == null) return;

        while (toggle.consumeClick()) {
            if (camera == null) start(client, player);
            else stop(client, "Freecam off");
        }
        while (faster.consumeClick()) speed(player, 1.3);
        while (slower.consumeClick()) speed(player, 1 / 1.3);
        if (camera == null) return;

        if (player.hurtTime > 0) {
            stop(client, "Freecam off: you took damage");
            return;
        }
        fly(client);
    }

    private void speed(LocalPlayer player, double factor) {
        speed = Math.max(0.1, Math.min(4, speed * factor));
        player.sendOverlayMessage(Component.literal(String.format("Freecam speed: %.1f", speed)));
    }

    private void start(Minecraft client, LocalPlayer player) {
        world = client.level;
        owner = player;
        velocity = Vec3.ZERO;

        ArmorStand cam = new ArmorStand(world, player.getX(), player.getY(), player.getZ());
        cam.setInvisible(true);
        cam.noPhysics = true;
        double y = player.getEyeY() - cam.getEyeHeight();
        cam.setPos(player.getX(), y, player.getZ());
        cam.setYRot(player.getYRot());
        cam.setXRot(player.getXRot());
        cam.yHeadRot = player.getYRot();
        cam.yHeadRotO = player.getYRot();
        cam.setOldPosAndRot();

        // A stand-in so you can still see yourself
        body = new RemotePlayer(world, player.getGameProfile()) {
            @Override
            public PlayerSkin getSkin() {
                return player.getSkin();
            }
        };
        body.setId(BODY_ID);
        body.setUUID(UUID.randomUUID());
        body.setPos(player.getX(), player.getY(), player.getZ());
        body.setYRot(player.getYRot());
        body.setXRot(player.getXRot());
        body.yBodyRot = player.yBodyRot;
        body.yBodyRotO = player.yBodyRot;
        body.yHeadRot = player.yHeadRot;
        body.yHeadRotO = player.yHeadRot;
        body.noPhysics = true;
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            body.setItemSlot(slot, player.getItemBySlot(slot).copy());
        }
        body.setOldPosAndRot();
        world.addEntity(body);

        savedInput = player.input;
        player.input = new ClientInput(); // the real player stands still
        savedView = client.options.getCameraType();
        client.options.setCameraType(CameraType.FIRST_PERSON);
        camera = cam;
        client.setCameraEntity(cam);
        player.sendOverlayMessage(Component.literal("Freecam on"));
    }

    private void stop(Minecraft client, String message) {
        if (body != null) world.removeEntity(BODY_ID, Entity.RemovalReason.DISCARDED);
        body = null;
        owner.input = savedInput;
        camera = null;
        client.options.setCameraType(savedView);
        if (client.player != null) {
            client.setCameraEntity(client.player);
            client.player.sendOverlayMessage(Component.literal(message));
        }
        owner = null;
    }

    // Smooth flight: WASD to move, Space up, Shift down, Sprint for a boost
    private void fly(Minecraft client) {
        double forward = axis(client.options.keyUp, client.options.keyDown);
        double left = axis(client.options.keyLeft, client.options.keyRight);
        double up = axis(client.options.keyJump, client.options.keyShift);

        double yaw = Math.toRadians(camera.getYRot());
        Vec3 wanted = new Vec3(-Math.sin(yaw) * forward + Math.cos(yaw) * left, up,
                Math.cos(yaw) * forward + Math.sin(yaw) * left);
        if (wanted.lengthSqr() > 0) {
            wanted = wanted.normalize().scale(speed * (client.options.keySprint.isDown() ? 2.5 : 1));
        }
        velocity = velocity.add(wanted.subtract(velocity).scale(0.35)); // ease in and out

        camera.setOldPosAndRot();
        camera.setPos(camera.getX() + velocity.x, camera.getY() + velocity.y, camera.getZ() + velocity.z);
    }

    private static double axis(KeyMapping positive, KeyMapping negative) {
        return (positive.isDown() ? 1 : 0) - (negative.isDown() ? 1 : 0);
    }
}
