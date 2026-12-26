package com.liftsync.config.mobile;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.FirebaseMessaging;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;

import java.io.ByteArrayInputStream;

import java.io.IOException;
import java.io.InputStream;

@Configuration
public class FirebaseConfig {

    @Bean
    public FirebaseMessaging firebaseApp(
            @Value("${firebase.service.mobile-account}") String serviceAccountJSON
    ) throws IOException {

        GoogleCredentials googleCredentials;
        try(InputStream stream = new ByteArrayInputStream(serviceAccountJSON.getBytes())) {

            googleCredentials = GoogleCredentials.fromStream(stream);

        }

        FirebaseOptions firebaseOptions = FirebaseOptions.builder()
                .setCredentials(googleCredentials)
                .build();


        FirebaseApp app = FirebaseApp.getApps().isEmpty() ?
               FirebaseApp.initializeApp(firebaseOptions) :
               FirebaseApp.getInstance();



        return FirebaseMessaging.getInstance(app);
    }
}
