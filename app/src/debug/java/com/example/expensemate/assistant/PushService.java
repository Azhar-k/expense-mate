package com.example.expensemate.assistant;

import androidx.annotation.NonNull;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

/** A push only says that something is waiting; the worker fetches it from the relay. */
public class PushService extends FirebaseMessagingService {
    @Override
    public void onMessageReceived(@NonNull RemoteMessage message) {
        RequestWorker.start(this);
    }

    @Override
    public void onNewToken(@NonNull String token) {
        LinkState link = new LinkState(this);
        if (link.isOn()) {
            link.setNewPushToken(token);
            RequestWorker.start(this);
        }
    }
}
