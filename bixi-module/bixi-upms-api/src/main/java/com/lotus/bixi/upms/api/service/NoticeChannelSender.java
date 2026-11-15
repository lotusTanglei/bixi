package com.lotus.bixi.upms.api.service;

import com.lotus.bixi.upms.api.constant.NoticeChannel;
import com.lotus.bixi.upms.api.dto.NoticeChannelRequest;
import com.lotus.bixi.upms.api.dto.NoticeChannelResult;

/**
 * Compile-time provider contract for one existing outbound notification channel.
 *
 * <p>Register implementations as Spring beans in the deployment's classpath.
 * Each external channel has at most one provider, including disabled providers;
 * duplicate registration fails at startup. IN_APP remains owned by SSE.
 * Providers depend on this API module; dispatch, tenant/recipient resolution,
 * configuration and transport implementations remain in the business module.</p>
 */
public interface NoticeChannelSender {

    /** A stable, non-null external channel; IN_APP is not a provider channel. */
    NoticeChannel channel();

    /**
     * Whether this provider accepts delivery. The dispatcher returns DISABLED
     * without invoking send when false, before checking the recipient address.
     */
    default boolean enabled() {
        return true;
    }

    /** Whether this adapter requires a user contact address before invocation. */
    default boolean requiresRecipientAddress() {
        return true;
    }

    /**
     * Deliver a request whose tenant and recipient address were resolved by the
     * dispatcher. Return an explicit outcome; runtime failures are recorded by
     * the dispatcher as SEND_EXCEPTION. Direct callers must enforce the same
     * tenant and enabled checks themselves.
     */
    NoticeChannelResult send(NoticeChannelRequest request);
}
