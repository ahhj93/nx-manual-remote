package io.github.ahhj93.nxmanualremote;

import android.app.Application;
import io.github.ahhj93.nxmanualremote.cam.Log;

public final class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Journal.open(this);
        Log.to(new Log.Sink() {
            @Override
            public void write(String line) {
                Journal.d(line);
            }
        });
    }
}
