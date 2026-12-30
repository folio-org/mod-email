package org.folio.domain;

import java.util.Arrays;

import org.folio.rest.jaxrs.model.DeliveryChannel;
import org.folio.rest.jaxrs.model.SesConfiguration;
import org.folio.rest.jaxrs.model.SmtpConfiguration;

import io.vertx.core.json.JsonObject;

/**
 * Event-bus envelope passed to {@code MailService.sendEmail}: the active delivery channel and the
 * configuration of that channel.
 *
 * @param channel       the delivery channel
 * @param configuration the configuration of the channel ({@link SmtpConfiguration} or
 *                      {@link SesConfiguration})
 */
public record ChannelConfiguration(DeliveryChannel.Channel channel, EmailConfiguration configuration) {

  static final String CHANNEL_FIELD = "channel";
  static final String CONFIGURATION_FIELD = "configuration";

  public JsonObject toJson() {
    return new JsonObject()
      .put(CHANNEL_FIELD, channel.value())
      .put(CONFIGURATION_FIELD, JsonObject.mapFrom(configuration));
  }

  /**
   * Parses the envelope.
   *
   * @throws IllegalArgumentException if the channel is missing or unknown, or the configuration is
   *                                  missing or invalid for the channel
   */
  public static ChannelConfiguration fromJson(JsonObject json) {
    var channel = parseChannel(json.getValue(CHANNEL_FIELD));
    var configurationJson = json.getValue(CONFIGURATION_FIELD);
    if (!(configurationJson instanceof JsonObject configuration)) {
      throw new IllegalArgumentException("Delivery channel configuration is not specified");
    }
    EmailConfiguration emailConfiguration = switch (channel) {
      case SMTP -> configuration.mapTo(SmtpConfiguration.class);
      case SES -> configuration.mapTo(SesConfiguration.class);
    };
    return new ChannelConfiguration(channel, emailConfiguration);
  }

  private static DeliveryChannel.Channel parseChannel(Object value) {
    return Arrays.stream(DeliveryChannel.Channel.values())
      .filter(channel -> channel.value().equals(value))
      .findFirst()
      .orElseThrow(() -> new IllegalArgumentException("Unknown delivery channel: " + value));
  }
}
