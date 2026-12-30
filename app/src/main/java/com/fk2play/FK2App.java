package com.fk2play;

import android.app.Application;

/** 3.1 : installe le journal de plantage avant tout le reste. */
public class FK2App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        CrashLog.install(this);
    }
}
