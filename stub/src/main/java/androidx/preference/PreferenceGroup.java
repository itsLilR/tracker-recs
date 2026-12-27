package androidx.preference;

import android.content.Context;

@SuppressWarnings("unused")
public abstract class PreferenceGroup extends Preference {

  public PreferenceGroup(Context context) {
    super(context);
    throw new RuntimeException("Stub!");
  }

  public boolean addPreference(Preference preference) {
    throw new RuntimeException("Stub!");
  }
}
