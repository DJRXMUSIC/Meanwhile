package app.meanwhile.bridge;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** The exact alarm for the standing routines (see {@link RoutineRunner}). */
public class RoutineReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !RoutineRunner.ACTION.equals(intent.getAction())) return;
        RoutineRunner.run(context, System.currentTimeMillis());
    }
}
