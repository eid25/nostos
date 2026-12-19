package com.eid.nostos;

import android.app.Activity;
import android.content.Context;

/** Every screen goes through here so the language choice always applies. */
public class BaseActivity extends Activity {

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(LocaleHelper.wrap(base));
    }
}
