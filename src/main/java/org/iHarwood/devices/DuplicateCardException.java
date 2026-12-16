package org.iHarwood.devices;

/**
 * The store rejected a session because this owner already has an online display on that card.
 * The unique index on owner plus card is the backstop; allocation also runs under a per-owner lock.
 */
public final class DuplicateCardException extends RuntimeException {

    private final String ownerId;
    private final String card;

    public DuplicateCardException(String ownerId, String card) {
        super("card already assigned");
        this.ownerId = ownerId;
        this.card = card;
    }

    public String ownerId() {
        return ownerId;
    }

    public String card() {
        return card;
    }
}
