package org.folio.services.email.impl;

import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.ext.mail.MailMessage;
import io.vertx.ext.mail.mailencoder.MailEncoder;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.folio.rest.jaxrs.model.SesConfiguration;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.sesv2.model.Destination;
import software.amazon.awssdk.services.sesv2.model.EmailContent;
import software.amazon.awssdk.services.sesv2.model.RawMessage;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;

/**
 * Sends a Vert.x {@link MailMessage} through Amazon SES (API v2) as a raw MIME message.
 *
 * <p>
 * Why the blocking client: Vert.x 5.0.6 pins Netty 4.2.9.Final, while the AWS SDK
 * {@code netty-nio-client} (needed by {@code SesV2AsyncClient}) targets Netty 4.1.x (4.1.138.Final).
 * Only one Netty can be on the classpath. Upstream Netty 4.2 support is not released yet
 * (aws/aws-sdk-java-v2#6757, PR #6205 are open), and aws/aws-sdk-java-v2#7501 reports that mixed
 * Netty versions fail with {@code IllegalStateException: unexpected message type: LastHttpContent$1}.
 * Alternatives that were rejected: the AWS CRT HTTP client (native code, musl/Alpine support unclear)
 * and a custom Vert.x based {@code SdkAsyncHttpClient} adapter (maintenance cost). Therefore the
 * blocking {@code SesV2Client} with {@code apache5-client} is used and every call is made on a worker
 * thread via {@link Vertx#executeBlocking}; it never runs on an event loop.
 */
public class SesMailSender {

  private static final Logger log = LogManager.getLogger(SesMailSender.class);

  private final Vertx vertx;
  private final SesClientProvider provider;

  public SesMailSender(Vertx vertx, SesClientProvider provider) {
    this.vertx = vertx;
    this.provider = provider;
  }

  /**
   * Sends the message through SES.
   *
   * @param tenantId the tenant identifier
   * @param message  the message built by the shared mail code
   * @param config   the tenant SES configuration
   * @return a future completed with the SES message id, or failed with the SDK error
   */
  public Future<String> send(String tenantId, MailMessage message, SesConfiguration config) {
    if (StringUtils.isBlank(message.getFrom())) {
      return Future.failedFuture(new IllegalArgumentException("'from' address is not specified"));
    }
    return vertx.executeBlocking(() -> {
      var client = provider.get(tenantId, config);
      var request = buildRequest(message, encode(message), config);
      var messageId = client.sendEmail(request).messageId();
      log.info("send:: email sent via SES, tenantId: {}, messageId: {}", tenantId, messageId);
      return messageId;
    }, false);
  }

  static SendEmailRequest buildRequest(MailMessage message, String rawMime, SesConfiguration config) {
    var destination = Destination.builder()
      .toAddresses(bareAddresses(message.getTo()))
      .ccAddresses(bareAddresses(message.getCc()))
      .bccAddresses(bareAddresses(message.getBcc()))
      .build();
    var request = SendEmailRequest.builder()
      .fromEmailAddress(bareAddress(message.getFrom()))
      .destination(destination)
      .content(EmailContent.builder()
        .raw(RawMessage.builder()
          .data(SdkBytes.fromString(rawMime, StandardCharsets.UTF_8))
          .build())
        .build());
    if (StringUtils.isNotBlank(config.getConfigurationSetName())) {
      request.configurationSetName(config.getConfigurationSetName());
    }
    return request.build();
  }

  static String encode(MailMessage message) {
    return new MailEncoder(message, hostname()).encode();
  }

  private static String hostname() {
    try {
      return InetAddress.getLocalHost().getHostName();
    } catch (Exception e) {
      log.debug("hostname:: cannot resolve local host name, using localhost", e);
      return "localhost";
    }
  }

  /**
   * The SES envelope (From, To, Cc, Bcc) takes bare addresses; display names, which may have been added
   * by the identity resolution, stay in the MIME headers of the raw message only.
   */
  private static List<String> bareAddresses(List<String> addresses) {
    return addresses == null ? List.of() : addresses.stream().map(SesMailSender::bareAddress).toList();
  }

  static String bareAddress(String address) {
    var trimmed = StringUtils.trimToEmpty(address);
    var start = trimmed.lastIndexOf('<');
    var end = trimmed.lastIndexOf('>');
    if (start >= 0 && end > start) {
      return trimmed.substring(start + 1, end).trim();
    }
    return trimmed;
  }
}
