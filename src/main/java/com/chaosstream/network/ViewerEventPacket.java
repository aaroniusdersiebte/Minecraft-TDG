package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * Server → Client Packet für Viewer-Event-Notifications
 * Wird an alle Clients gesendet wenn ein Viewer-Event ausgelöst wird
 */
public class ViewerEventPacket {
    public static final Identifier ID = new Identifier("chaosstream", "viewer_event");

    public final String viewerName;
    public final String eventType;  // REVIVE, SURPRISE, SUPPORT, PUSH
    public final String target;     // NPC-Name oder Event-Ergebnis
    public final long timestamp;    // Server-Zeit für Sortierung

    public ViewerEventPacket(String viewerName, String eventType, String target) {
        this.viewerName = viewerName;
        this.eventType = eventType;
        this.target = target;
        this.timestamp = System.currentTimeMillis();
    }

    public ViewerEventPacket(String viewerName, String eventType, String target, long timestamp) {
        this.viewerName = viewerName;
        this.eventType = eventType;
        this.target = target;
        this.timestamp = timestamp;
    }

    /**
     * Schreibt Packet in Buffer
     */
    public void write(PacketByteBuf buf) {
        buf.writeString(viewerName);
        buf.writeString(eventType);
        buf.writeString(target);
        buf.writeLong(timestamp);
    }

    /**
     * Liest Packet aus Buffer
     */
    public static ViewerEventPacket read(PacketByteBuf buf) {
        String viewerName = buf.readString();
        String eventType = buf.readString();
        String target = buf.readString();
        long timestamp = buf.readLong();
        return new ViewerEventPacket(viewerName, eventType, target, timestamp);
    }
}
