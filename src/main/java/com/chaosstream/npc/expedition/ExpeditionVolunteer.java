package com.chaosstream.npc.expedition;

import java.util.UUID;

/**
 * Ein Viewer, der sich per !expedition für den aktuellen Tag als Expeditions-Teilnehmer gemeldet hat.
 */
public record ExpeditionVolunteer(String viewerName, UUID workerUuid, long optInAt) {
}
