package org.folio.services.email.impl;

import static io.vertx.core.Future.failedFuture;
import static java.lang.String.format;
import static java.lang.System.currentTimeMillis;
import static java.util.stream.Collectors.toMap;
import static org.apache.commons.lang3.StringUtils.isNoneBlank;
import static org.folio.rest.impl.base.AbstractEmail.RETRY_MAX_ATTEMPTS;
import static org.folio.util.EmailUtils.getMessageConfig;

import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import javax.ws.rs.core.MediaType;

import io.vertx.core.MultiMap;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.folio.rest.jaxrs.model.Attachment;
import org.folio.domain.ChannelConfiguration;
import org.folio.domain.EmailConfiguration;
import org.folio.rest.jaxrs.model.EmailEntity;
import org.folio.rest.jaxrs.model.EmailHeader;
import org.folio.rest.jaxrs.model.Identity;
import org.folio.rest.jaxrs.model.SesConfiguration;
import org.folio.rest.jaxrs.model.SmtpConfiguration;
import org.folio.services.email.MailService;

import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.mail.MailAttachment;
import io.vertx.ext.mail.MailMessage;

public class MailServiceImpl implements MailService {

  private static final Logger log = LogManager.getLogger(MailServiceImpl.class);
  private static final String ERROR_SENDING_EMAIL = "Error in the 'mod-email' module, the module didn't send email | message: %s";
  private static final String ERROR_ATTACHMENT_DATA = "Error attaching the `%s` file to email!";
  private static final String INCORRECT_ATTACHMENT_DATA = "No data attachment!";

  private final MailClientProvider mailClientProvider;
  private final SesMailSender sesMailSender;

  public MailServiceImpl(Vertx vertx) {
    this(vertx, new MailClientProvider(vertx), new SesMailSender(vertx, new SesClientProvider()));
  }

  MailServiceImpl(Vertx vertx, MailClientProvider mailClientProvider, SesMailSender sesMailSender) {
    this.mailClientProvider = mailClientProvider;
    this.sesMailSender = sesMailSender;
  }

  @Override
  public Future<JsonObject> sendEmail(String tenantId, JsonObject configJson, JsonObject emailJson) {
    log.debug("sendEmail:: parameters configJson: JsonObject, emailJson: JsonObject");

    try {
      var channelConfiguration = ChannelConfiguration.fromJson(configJson);
      log.debug("sendEmail:: delivery channel: {}", channelConfiguration::channel);

      EmailEntity emailEntity = emailJson.mapTo(EmailEntity.class);
      MailMessage mailMessage = getMailMessage(emailEntity, channelConfiguration.configuration());
      long start = currentTimeMillis();

      log.info("sendEmail:: Sending email via {}: attempt {}/{} for tenant {}",
        channelConfiguration.channel(), emailEntity.getAttemptCount() + 1, RETRY_MAX_ATTEMPTS,
        tenantId);

      Future<?> result = switch (channelConfiguration.channel()) {
        case SMTP -> {
          var smtpConfiguration = (SmtpConfiguration) channelConfiguration.configuration();
          yield mailClientProvider.get(tenantId, smtpConfiguration)
            .compose(mailClient -> mailClient.sendMail(mailMessage));
        }
        case SES -> sesMailSender.send(tenantId, mailMessage,
          (SesConfiguration) channelConfiguration.configuration());
      };

      return result
        .onSuccess(r -> log.info("sendEmail:: Email sent in {} ms", currentTimeMillis() - start))
        .onFailure(t -> log.warn("sendEmail:: Failed to send email: ", t))
        .map(emailJson);
    } catch (Exception ex) {
      log.warn("sendEmail:: {}", format(ERROR_SENDING_EMAIL, ex), ex);
      return failedFuture(ex.getMessage());
    }
  }

  public SmtpConfiguration getMailConfig(String tenantId) {
    return mailClientProvider.getConfiguration(tenantId);
  }

  static MailMessage getMailMessage(EmailEntity emailEntity, EmailConfiguration configuration) {
    log.debug("getMailMessage:: configuration present");

    MailMessage mailMessage = new MailMessage()
      .setFrom(resolveFrom(emailEntity.getFrom(), configuration))
      .setTo(getMessageConfig(emailEntity.getTo()))
      .setSubject(getMessageConfig(emailEntity.getHeader()))
      .setAttachment(getMailAttachments(emailEntity.getAttachments()));

    List<String> bcc = resolveBcc(emailEntity.getBcc(), configuration);
    if (!bcc.isEmpty()) {
      mailMessage.setBcc(bcc);
    }

    String outputFormat = emailEntity.getOutputFormat();
    if (StringUtils.isNoneBlank(outputFormat) && outputFormat.trim().equalsIgnoreCase(MediaType.TEXT_HTML)) {
      log.info("getMailMessage:: Email is not text/html");
      mailMessage.setHtml(getMessageConfig(emailEntity.getBody()));
    } else {
      log.info("getMailMessage:: Email is text/html");
      mailMessage.setText(getMessageConfig(emailEntity.getBody()));
    }

    addHeadersFromConfiguration(mailMessage, configuration);

    log.info("getMailMessage:: result: MailMessage");
    return mailMessage;
  }

  private static List<MailAttachment> getMailAttachments(List<Attachment> attachments) {
    log.debug("getMailAttachments:: parameters attachments: list of {}", attachments::size);
    return attachments.stream()
      .map(MailServiceImpl::getMailAttachment)
      .collect(Collectors.toList());
  }

  private static MailAttachment getMailAttachment(Attachment data) {
    log.debug("getMailAttachments:: parameters data: Attachment");
    if (Objects.isNull(data) || StringUtils.isEmpty(data.getData())) {
      log.warn("getMailAttachment:: {}", INCORRECT_ATTACHMENT_DATA);
      return MailAttachment.create().setData(Buffer.buffer());
    }
    return MailAttachment.create()
      .setContentType(data.getContentType())
      .setName(data.getName())
      .setDescription(data.getDescription())
      .setDisposition(data.getDisposition())
      .setContentId(data.getContentId())
      .setData(getAttachmentData(data));
  }

  private static Buffer getAttachmentData(Attachment data) {
    log.debug("getAttachmentData:: parameters data: Attachment");
    String file = data.getData();
    if (StringUtils.isEmpty(file)) {
      log.warn("getAttachmentData:: {}", ERROR_ATTACHMENT_DATA);
      return Buffer.buffer();
    }
    // Decode incoming data from JSON
    byte[] decode = Base64.getDecoder().decode(file);
    return Buffer.buffer(decode);
  }

  static String resolveFrom(String emailFrom, EmailConfiguration configuration) {
    String defaultFrom = getMessageConfig(emailFrom);
    List<Identity> identities = configuration.getIdentities();
    if (StringUtils.isBlank(emailFrom) || identities == null || identities.isEmpty()) {
      return defaultFrom;
    }
    return resolveAddress(emailFrom, identities);
  }

  static List<String> resolveBcc(List<String> emailBcc, EmailConfiguration configuration) {
    if (emailBcc == null || emailBcc.isEmpty()) {
      return List.of();
    }
    List<Identity> identities = configuration.getIdentities();
    return emailBcc.stream()
      .map(StringUtils::trimToEmpty)
      .filter(StringUtils::isNotBlank)
      .map(address -> identities == null || identities.isEmpty()
        ? address
        : resolveAddress(address, identities))
      .toList();
  }

  private static String resolveAddress(String address, List<Identity> identities) {
    return identities.stream()
      .filter(identity -> address.equals(identity.getAddress()))
      .findFirst()
      .map(MailServiceImpl::formatIdentity)
      .orElse(address);
  }

  private static String formatIdentity(Identity identity) {
    if (StringUtils.isBlank(identity.getName())) {
      return identity.getAddress();
    }
    return String.format("\"%s\" <%s>", identity.getName(), identity.getAddress());
  }

  public static void addHeadersFromConfiguration(MailMessage message, EmailConfiguration configuration) {
    log.debug("addHeadersFromConfiguration:: parameters message: MailMessage, " +
        "configuration present");
    Map<String, String> headers = configuration.getEmailHeaders().stream()
      .filter(header -> isNoneBlank(header.getName(), header.getValue()))
      .collect(toMap(EmailHeader::getName, EmailHeader::getValue));

    if (headers.isEmpty()) {
      log.warn("addHeadersFromConfiguration:: No headers found in configuration");
      return;
    }

    if (message.getHeaders() == null) {
      log.debug("addHeadersFromConfiguration:: No headers found in the mail message");
      message.setHeaders(MultiMap.caseInsensitiveMultiMap());
    }

    log.debug("addHeadersFromConfiguration:: Adding headers");
    message.getHeaders().addAll(headers);
  }
}
