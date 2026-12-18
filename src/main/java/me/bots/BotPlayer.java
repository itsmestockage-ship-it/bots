package me.bots;

import com.google.common.collect.HashMultimap;
import com.google.common.collect.Multimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import org.bukkit.Location;
import org.bukkit.craftbukkit.CraftWorld;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** A real ServerPlayer with no client: vanilla knockback, animations, combat and tracking all apply. */
public final class BotPlayer extends ServerPlayer {
    public record Spec(String name, Location spawn, BotBrain.Kind kind, Difficulty diff,
                       GameProfile skin, Style style, boolean walk) {}

    public BotBrain brain;
    public Spec spec;

    private BotPlayer(MinecraftServer s, ServerLevel l, GameProfile p) {
        super(s, l, p, ClientInformation.createDefault());
    }

    public static BotPlayer create(String name, Location loc, GameProfile skinSource) {
        MinecraftServer server = MinecraftServer.getServer();
        ServerLevel level = ((CraftWorld) loc.getWorld()).getHandle();
        UUID id = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
        GameProfile profile = new GameProfile(id, name);
        if (skinSource != null) {
            Multimap<String, Property> m = HashMultimap.create();
            for (Property pr : skinSource.getProperties().values()) m.put(pr.name(), pr);
            profile = new GameProfile(id, name, new PropertyMap(m));
        }
        BotPlayer bot = new BotPlayer(server, level, profile);
        bot.setPos(loc.getX(), loc.getY(), loc.getZ());
        server.getPlayerList().placeNewPlayer(new FakeConnection(), bot, CommonListenerCookie.createInitial(profile, false));
        return bot;
    }

    @Override public void tick() {
        if (getServer().getTickCount() % 10 == 0 && connection != null) {
            connection.resetPosition();
            serverLevel().getChunkSource().move(this);   // keeps entity tracking so others see it
        }
        if (isAlive() && brain != null) brain.tick();    // sets zza/xxa/jump/yaw/pitch
        try { super.tick(); doTick(); } catch (NullPointerException ignored) {}
    }

    /** Connection that swallows every outbound packet. */
    static final class FakeConnection extends Connection {
        FakeConnection() {
            super(PacketFlow.SERVERBOUND);
            this.channel = new EmbeddedChannel(new ChannelOutboundHandlerAdapter() {
                @Override public void write(ChannelHandlerContext c, Object m, ChannelPromise p) {
                    ReferenceCountUtil.release(m); p.setSuccess();
                }
            });
            this.address = new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);
        }
        @Override public void setReadOnly() {}
        @Override public void handleDisconnection() {}
        @Override public void setListenerForServerboundHandshake(PacketListener l) {}
        @Override public <T extends PacketListener> void setupInboundProtocol(ProtocolInfo<T> i, T l) {}
    }
}
