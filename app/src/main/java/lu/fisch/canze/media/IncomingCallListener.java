package lu.fisch.canze.media;

/** Receives ringing calls from {@link CallTracker}. Called on the main thread. */
public interface IncomingCallListener {

    /** A call is ringing, or the ringing call's details changed. */
    void onIncomingCall(IncomingCall call);

    /** The ringing call was answered, declined, missed or hung up. */
    void onCallCleared();
}
