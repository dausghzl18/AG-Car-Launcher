package com.gathin.glasscar;

import android.app.Notification;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.HashSet;
import java.util.Set;

/**
 * Switched on by the person in Settings → Notification access, and only then. Android requires it for two
 * things the dashboard shows: the song playing in any app (its media session: title, artist, cover) and
 * the next turn from a navigation app (the ongoing notification Google Maps and Waze post while navigating).
 * It keeps the latest navigation notification and nothing else, reads no other notification, and does no
 * work of its own: everything else is ignored as soon as its package is seen.
 */
public class MediaListener extends NotificationListenerService {

    /** The next turn, as the navigation app shows it. */
    static final class Turn {
        final String pkg;
        final String key;
        final CharSequence title, text, sub;
        final Icon icon;

        Turn(String pkg, String key, CharSequence title, CharSequence text, CharSequence sub, Icon icon) {
            this.pkg = pkg;
            this.key = key;
            this.title = title;
            this.text = text;
            this.sub = sub;
            this.icon = icon;
        }
    }

    // All on the main thread: the listener's callbacks and the activity both run there.
    static Turn turn;
    static Runnable onTurnChanged;
    static Set<String> navPackages = new HashSet<>(Shortcuts.NAV_PACKAGES);

    static void setNavPackages(Set<String> packages) {
        navPackages = new HashSet<>(packages);
    }

    @Override
    public void onListenerConnected() {
        turn = null;
        try {
            for (StatusBarNotification sbn : getActiveNotifications()) onNotificationPosted(sbn);
        } catch (SecurityException | NullPointerException e) {
            // Access was switched off as we connected.
        }
        changed();
    }

    @Override
    public void onListenerDisconnected() {
        turn = null;
        changed();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (!navPackages.contains(sbn.getPackageName())) return;
        Notification n = sbn.getNotification();
        if ((n.flags & Notification.FLAG_ONGOING_EVENT) == 0) return;
        Bundle extras = n.extras;
        CharSequence title = extras.getCharSequence(Notification.EXTRA_TITLE);
        if (title == null || title.length() == 0) return;
        turn = new Turn(sbn.getPackageName(), sbn.getKey(), title,
                extras.getCharSequence(Notification.EXTRA_TEXT),
                extras.getCharSequence(Notification.EXTRA_SUB_TEXT), n.getLargeIcon());
        changed();
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (turn != null && turn.key.equals(sbn.getKey())) {
            turn = null;
            changed();
        }
    }

    private static void changed() {
        if (onTurnChanged != null) onTurnChanged.run();
    }
}
