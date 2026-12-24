package dawnwalker.dev.worldhopper.utilities;

/**
 * Outcome of {@link Database#saveAndMaybeRelease(PlayerState, boolean, String)}.
 */
public enum SaveResult {

    /** The row was updated (and released if requested). A history row was written. */
    SAVED,

    /**
     * The fenced UPDATE matched 0 rows: this server no longer owns the player (another server claimed it,
     * or the lease was already released). Nothing was written. The caller must NOT keep using this state.
     */
    REJECTED,

    /** The database could not be reached or the statement failed. The transaction was rolled back. */
    ERROR;

    public boolean saved() {
        return this == SAVED;
    }
}
