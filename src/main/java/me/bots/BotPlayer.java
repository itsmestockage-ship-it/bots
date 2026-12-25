package me.bots;

import com.destroystokyo.paper.profile.ProfileProperty;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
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
import java.util.List;
import java.util.UUID;

/** A real ServerPlayer with no client: vanilla knockback, animations, combat and tracking all apply. */
public final class BotPlayer extends ServerPlayer {
    public BotBrain brain;
    public String botName, kitName;
    public Location home;
    public List<ProfileProperty> skin;

    private BotPlayer(MinecraftServer s, ServerLevel l, GameProfile p) {
        super(s, l, p, ClientInformation.createDefault());
    }

    public static BotPlayer create(String name, Location loc, List<ProfileProperty> skin) {
        MinecraftServer server = MinecraftServer.getServer();
        ServerLevel level = ((CraftWorld) loc.getWorld()).getHandle();
        UUID id = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
        GameProfile profile = new GameProfile(id, name);
        if (skin != null)
            for (ProfileProperty pp : skin)
                profile.getProperties().put(pp.getName(), new Property(pp.getName(), pp.getValue(), pp.getSignature()));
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
        // A server-side player never updates its own fall distance (vanilla trusts the client for that).
        // Without it there are no crits, no mace smash and no fall damage. We call vanilla's check, and if it
        // did not track the fall (fallDistance unchanged), we track it by hand.
        if (isAlive()) {
            if (hasLast) {
                float before = (float) fallDistance;
                try { doCheckFallDamage(getX() - lx, getY() - ly, getZ() - lz, onGround()); } catch (RuntimeException ignored) {}
                double dy = getY() - ly;
                if (!onGround()) { if (dy < 0 && (float) fallDistance == before) fallDistance += -dy; }
                else if (fallDistance > 0 && (float) fallDistance == before) fallDistance = 0;
                if (isInWater() || onClimbable()) fallDistance = 0;
            }
            if (!hasLast || onGround() || isInWater() || onClimbable()) peakY = getY(); else peakY = Math.max(peakY, getY());
            lx = getX(); ly = getY(); lz = getZ(); hasLast = true;
        }
    }
    private double lx, ly, lz, peakY; private boolean hasLast;
    /** How far we have really fallen (independent of vanilla's fall tracking). Used to guarantee crits and mace smashes. */
    public float myFall() { return (float) Math.max(0, peakY - getY()); }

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
