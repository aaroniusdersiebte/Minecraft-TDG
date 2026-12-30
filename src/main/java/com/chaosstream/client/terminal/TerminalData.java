package com.chaosstream.client.terminal;

import com.chaosstream.client.widget.CommandListWidget;
import com.chaosstream.client.widget.NPCListWidget;
import com.chaosstream.network.ChaosCommandStatePacket;
import com.chaosstream.network.EconomyDataPacket;
import com.chaosstream.network.ExpeditionDataPacket;
import com.chaosstream.network.MapDataPacket;
import com.chaosstream.network.ResourceFlowDataPacket;
import com.chaosstream.network.VillageDataPacket;

/** Server-Daten und Widgets, die sich Screen und Tabs teilen. */
public final class TerminalData {
    public ResourceFlowDataPacket resourceFlowData;
    public EconomyDataPacket economyData;
    public MapDataPacket mapData;
    public ExpeditionDataPacket expeditionData;
    public VillageDataPacket villageData;
    public ChaosCommandStatePacket commandState;

    public NPCListWidget npcListWidget;
    public CommandListWidget commandListWidget;
    public int commandsFooterY;
}
