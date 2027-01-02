package com.logiflow.notification.domain.service;

import com.logiflow.notification.domain.model.Channel;

// One bean for each channel with a provider. An exception is a failed attempt: it must not
// quote the content, because its class is saved and logged.
public interface ChannelSender {

    Channel channel();

    void send(String accountId, String title, String body);
}
