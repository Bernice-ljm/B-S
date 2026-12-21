package edu.zju.approval.workflow.snapshot;

import static edu.zju.approval.workflow.snapshot.SnapshotCodecException.Reason;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Set;

abstract class WorkflowSnapshotJsonSupport {

  private static final int MAX_JSON_DEPTH = 64;

  protected final ObjectMapper objectMapper;

  @SuppressWarnings("deprecation")
  protected WorkflowSnapshotJsonSupport(ObjectMapper objectMapper) {
    if (objectMapper == null) {
      throw new IllegalArgumentException("object mapper is required");
    }
    this.objectMapper = objectMapper
      .copy()
      .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
      .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    this.objectMapper.getFactory().setStreamReadConstraints(
      StreamReadConstraints.builder().maxNestingDepth(MAX_JSON_DEPTH).build()
    );
  }

  protected final JsonNode readObject(String json, String description) {
    if (json == null || json.isBlank()) {
      throw failure(Reason.JSON_FORMAT, description + " JSON is required");
    }
    try {
      JsonNode value = objectMapper.readTree(json);
      if (value == null || !value.isObject()) {
        throw failure(Reason.STRUCTURE, description + " must be a JSON object");
      }
      return value;
    } catch (SnapshotCodecException ex) {
      throw ex;
    } catch (Exception ex) {
      throw failure(Reason.JSON_FORMAT, description + " JSON is malformed", ex);
    }
  }

  protected final String canonicalString(JsonNode value) {
    try {
      return objectMapper.writeValueAsString(canonicalize(value));
    } catch (Exception ex) {
      throw failure(Reason.JSON_FORMAT, "snapshot cannot be serialized", ex);
    }
  }

  protected final JsonNode canonicalize(JsonNode value) {
    if (value.isObject()) {
      ObjectNode sorted = object();
      var names = new ArrayList<String>();
      value.fieldNames().forEachRemaining(names::add);
      names.sort(String::compareTo);
      names.forEach(name -> sorted.set(name, canonicalize(value.get(name))));
      return sorted;
    }
    if (value.isArray()) {
      ArrayNode result = array();
      value.forEach(item -> result.add(canonicalize(item)));
      return result;
    }
    if (value.isBigDecimal()) {
      BigDecimal decimal = value.decimalValue().stripTrailingZeros();
      return JsonNodeFactory.instance.numberNode(
        decimal.scale() < 0 ? decimal.setScale(0) : decimal
      );
    }
    return value;
  }

  protected static String sha256(String canonicalJson) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(
        canonicalJson.getBytes(StandardCharsets.UTF_8)
      );
      return "sha256:" + java.util.HexFormat.of().formatHex(digest);
    } catch (Exception ex) {
      throw new IllegalStateException("SHA-256 is unavailable", ex);
    }
  }

  protected static void exactFields(
    JsonNode object,
    Set<String> expected,
    String description
  ) {
    if (!object.isObject()) {
      throw failure(Reason.STRUCTURE, description + " must be an object");
    }
    var actual = new java.util.HashSet<String>();
    object.fieldNames().forEachRemaining(actual::add);
    if (!actual.equals(expected)) {
      throw failure(
        Reason.STRUCTURE,
        description +
          " fields differ; expected " +
          expected +
          " but found " +
          actual
      );
    }
  }

  protected static JsonNode requiredObject(JsonNode parent, String field) {
    JsonNode value = parent.get(field);
    if (value == null || !value.isObject()) {
      throw failure(Reason.STRUCTURE, field + " must be an object");
    }
    return value;
  }

  protected static JsonNode requiredArray(JsonNode parent, String field) {
    JsonNode value = parent.get(field);
    if (value == null || !value.isArray()) {
      throw failure(Reason.STRUCTURE, field + " must be an array");
    }
    return value;
  }

  protected static String requiredText(JsonNode parent, String field) {
    JsonNode value = parent.get(field);
    if (value == null || !value.isTextual() || value.textValue().isBlank()) {
      throw failure(Reason.STRUCTURE, field + " must be a non-blank string");
    }
    return value.textValue();
  }

  protected static String requiredHash(JsonNode parent, String field) {
    String value = requiredText(parent, field);
    if (!value.matches("sha256:[0-9a-f]{64}")) {
      throw failure(Reason.STRUCTURE, field + " must be a sha256 hash");
    }
    return value;
  }

  protected static boolean requiredBoolean(JsonNode parent, String field) {
    JsonNode value = parent.get(field);
    if (value == null || !value.isBoolean()) {
      throw failure(Reason.STRUCTURE, field + " must be a boolean");
    }
    return value.booleanValue();
  }

  protected static long positiveLong(JsonNode parent, String field) {
    JsonNode value = parent.get(field);
    if (
      value == null ||
      !value.isIntegralNumber() ||
      !value.canConvertToLong() ||
      value.longValue() <= 0
    ) {
      throw failure(Reason.STRUCTURE, field + " must be a positive integer");
    }
    return value.longValue();
  }

  protected static int positiveInt(JsonNode parent, String field) {
    JsonNode value = parent.get(field);
    if (
      value == null ||
      !value.isIntegralNumber() ||
      !value.canConvertToInt() ||
      value.intValue() <= 0
    ) {
      throw failure(Reason.STRUCTURE, field + " must be a positive integer");
    }
    return value.intValue();
  }

  protected static <E extends Enum<E>> E enumValue(
    JsonNode parent,
    String field,
    Class<E> type
  ) {
    String value = requiredText(parent, field);
    try {
      return Enum.valueOf(type, value);
    } catch (IllegalArgumentException ex) {
      throw failure(
        Reason.UNSUPPORTED_TYPE,
        "unknown " + field + ": " + value,
        ex
      );
    }
  }

  protected static Instant canonicalInstant(String value) {
    try {
      Instant instant = Instant.parse(value);
      if (!instant.toString().equals(value)) {
        throw failure(
          Reason.STRUCTURE,
          "effectiveAt must use canonical UTC instant format"
        );
      }
      return instant;
    } catch (SnapshotCodecException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      throw failure(
        Reason.STRUCTURE,
        "effectiveAt must be an ISO-8601 UTC instant",
        ex
      );
    }
  }

  protected final ObjectNode object() {
    return objectMapper.createObjectNode();
  }

  protected final ArrayNode array() {
    return objectMapper.createArrayNode();
  }

  protected static SnapshotCodecException failure(
    Reason reason,
    String message
  ) {
    return new SnapshotCodecException(reason, message);
  }

  protected static SnapshotCodecException failure(
    Reason reason,
    String message,
    Throwable cause
  ) {
    return new SnapshotCodecException(reason, message, cause);
  }

  protected static final class Counter {

    int nodes;
  }
}
