package org.folio.services.email.impl;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.folio.rest.jaxrs.model.SesConfiguration;
import software.amazon.awssdk.http.SdkHttpClient;
import software.amazon.awssdk.http.apache5.Apache5HttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sesv2.SesV2Client;

/**
 * Provides one blocking {@link SesV2Client} per tenant.
 *
 * <p>
 * A tenant client is rebuilt (and the previous one closed) when the configured region changes.
 * All tenant clients share a single, lazily created {@link Apache5HttpClient}. The SDK wraps an
 * HTTP client passed via {@code httpClient(...)} so that {@code SesV2Client.close()} does not close
 * it; the shared instance is closed only in {@link #cleanAll()}.
 *
 * <p>
 * Building a client may read the AWS profile files or call the instance metadata service
 * (region and credentials resolution), so {@link #get} must not be called on an event loop.
 */
public class SesClientProvider {

  static final Duration API_CALL_TIMEOUT = Duration.ofSeconds(25);

  private static final Logger log = LogManager.getLogger(SesClientProvider.class);

  private final Map<String, ClientHolder> clients = new ConcurrentHashMap<>();
  private SdkHttpClient sharedHttpClient;

  /**
   * Returns the SES client of the tenant, creating or rebuilding it when needed.
   *
   * @param tenantId the tenant identifier
   * @param config   the SES configuration of the tenant
   * @return the SES client
   */
  public SesV2Client get(String tenantId, SesConfiguration config) {
    var region = StringUtils.trimToNull(config.getRegion());
    return clients.compute(tenantId, (key, holder) -> {
      if (holder != null && Objects.equals(holder.region(), region)) {
        return holder;
      }
      log.info("get:: creating SES client for tenant {}", tenantId);
      // build first: if creation fails, the previous (still open) client stays cached
      var newHolder = new ClientHolder(createClient(region), region);
      if (holder != null) {
        log.info("get:: region changed for tenant {}, closing previous SES client", tenantId);
        closeQuietly(holder.client());
      }
      return newHolder;
    }).client();
  }

  /**
   * Closes and removes the client of the tenant. The shared HTTP client stays open.
   *
   * @param tenantId the tenant identifier
   */
  public void remove(String tenantId) {
    var holder = clients.remove(tenantId);
    if (holder != null) {
      log.info("remove:: closing SES client for tenant {}", tenantId);
      closeQuietly(holder.client());
    }
  }

  /**
   * Closes all tenant clients and the shared HTTP client. Intended for shutdown.
   */
  public void cleanAll() {
    new ArrayList<>(clients.keySet()).forEach(this::remove);
    synchronized (this) {
      if (sharedHttpClient != null) {
        sharedHttpClient.close();
        sharedHttpClient = null;
      }
    }
  }

  private SesV2Client createClient(String region) {
    var builder = SesV2Client.builder()
      .httpClient(getSharedHttpClient())
      .overrideConfiguration(c -> c.apiCallTimeout(API_CALL_TIMEOUT));
    if (region != null) {
      builder.region(Region.of(region));
    }
    return builder.build();
  }

  private synchronized SdkHttpClient getSharedHttpClient() {
    if (sharedHttpClient == null) {
      sharedHttpClient = Apache5HttpClient.builder().build();
    }
    return sharedHttpClient;
  }

  private static void closeQuietly(SesV2Client client) {
    try {
      client.close();
    } catch (Exception e) {
      log.warn("closeQuietly:: failed to close SES client", e);
    }
  }

  private record ClientHolder(SesV2Client client, String region) {}
}
