package org.folio.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import org.folio.rest.jaxrs.model.Identity;
import org.folio.rest.jaxrs.model.Parameter;
import org.junit.Test;

public class IdentityValidationTest {

  @Test
  public void collectDuplicateIdentityAddresses_null_returnsEmpty() {
    assertTrue(IdentityValidation.collectDuplicateIdentityAddresses(null).isEmpty());
  }

  @Test
  public void collectDuplicateIdentityAddresses_empty_returnsEmpty() {
    assertTrue(IdentityValidation.collectDuplicateIdentityAddresses(List.of()).isEmpty());
  }

  @Test
  public void collectDuplicateIdentityAddresses_unique_returnsEmpty() {
    var identities = List.of(identity("a@folio.org"), identity("b@folio.org"));

    assertTrue(IdentityValidation.collectDuplicateIdentityAddresses(identities).isEmpty());
  }

  @Test
  public void collectDuplicateIdentityAddresses_duplicate_returnsOneParameter() {
    var identities = List.of(identity("a@folio.org"), identity("b@folio.org"), identity("a@folio.org"));

    var parameters = IdentityValidation.collectDuplicateIdentityAddresses(identities);

    assertEquals(1, parameters.size());
    assertEquals("value.identities", parameters.getFirst().getKey());
    assertEquals("duplicate address: a@folio.org", parameters.getFirst().getValue());
  }

  @Test
  public void collectDuplicateIdentityAddresses_tripleOccurrence_isReportedOnce() {
    var identities = List.of(identity("a@folio.org"), identity("a@folio.org"), identity("a@folio.org"));

    assertEquals(1, IdentityValidation.collectDuplicateIdentityAddresses(identities).size());
  }

  @Test
  public void collectDuplicateIdentityAddresses_severalDuplicates_keepsOrderOfFirstDuplicate() {
    var identities = List.of(identity("b@folio.org"), identity("a@folio.org"),
      identity("a@folio.org"), identity("b@folio.org"));

    var values = IdentityValidation.collectDuplicateIdentityAddresses(identities).stream()
      .map(Parameter::getValue)
      .toList();

    assertEquals(List.of("duplicate address: a@folio.org", "duplicate address: b@folio.org"), values);
  }

  @Test
  public void collectDuplicateIdentityAddresses_nullAddresses_areNotDuplicates() {
    var identities = new ArrayList<Identity>();
    identities.add(new Identity());
    identities.add(new Identity());

    assertTrue(IdentityValidation.collectDuplicateIdentityAddresses(identities).isEmpty());
  }

  @Test
  public void constructor_isPrivateAndThrows() throws Exception {
    var ctor = IdentityValidation.class.getDeclaredConstructor();
    assertTrue(Modifier.isPrivate(ctor.getModifiers()));

    ctor.setAccessible(true);

    var exception = assertThrows(InvocationTargetException.class, ctor::newInstance);
    assertTrue(exception.getCause() instanceof IllegalStateException);
  }

  private static Identity identity(String address) {
    return new Identity().withAddress(address).withName("name");
  }
}
