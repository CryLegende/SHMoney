package org.Cry_Legende.sHMoney.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

/**
 * Un petit mot vient de partir avec un virement ou une demande d'argent. Pour les plugins qui lisent les messages privés
 * (modération) ; non annulable, lancé sur le fil principal.
 */
public final class MotEnvoyeEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final String recipientName;
    private final String message;

    public MotEnvoyeEvent(Player player, String recipientName, String message) {
        this.player = player;
        this.recipientName = recipientName;
        this.message = message;
    }

    /** Le joueur qui a écrit le petit mot. */
    public Player getPlayer() {
        return player;
    }

    /** Le pseudo du joueur à qui il est destiné. */
    public String getRecipientName() {
        return recipientName;
    }

    public String getMessage() {
        return message;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
