package edu.zju.approval.receipt.ocr;

import static edu.zju.approval.receipt.ocr.ReceiptOcrException.Reason;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.attachment.LocalAttachmentStorage;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
@ConditionalOnExpression(
  "${app.persistence.enabled:true} and ${app.ocr.enabled:true}"
)
public class ReceiptOcrService {

  private static final Logger log = LoggerFactory.getLogger(ReceiptOcrService.class);

  private static final Pattern RECEIPT_NUMBER = Pattern.compile(
    "(?i)(?:发票号码|票据号码|invoice\\s*(?:no|number)?)[：:#\\s]*([A-Z0-9-]{6,32})"
  );
  private static final Pattern INVOICE_DATE = Pattern.compile(
    "(?:开票日期|日期)[：:\\s]*(20\\d{2}[年./-]\\d{1,2}[月./-]\\d{1,2}日?)"
  );
  private static final Pattern AMOUNT = Pattern.compile(
    "(?:价税合计|合计|金额)[^\\d]{0,12}[¥￥]?\\s*([0-9][0-9,]*\\.[0-9]{2})"
  );
  private static final Pattern INVOICE_CODE = Pattern.compile(
    "(?:发票代码)[：:#\\s]*([0-9]{10,12})"
  );
  private static final Pattern SELLER = Pattern.compile(
    "(?:销售方名称|销方名称)[：:\\s]*([^\\r\\n]{2,200})"
  );
  private static final Pattern BUYER = Pattern.compile(
    "(?:购买方名称|购方名称)[：:\\s]*([^\\r\\n]{2,200})"
  );
  private static final Pattern ENGLISH_RECEIPT_NUMBER = Pattern.compile(
    "(?i)invoice\\s*(?:no|number)\\s*[:#]?\\s*([A-Z0-9-]{6,32})"
  );
  private static final Pattern ENGLISH_INVOICE_DATE = Pattern.compile(
    "(?i)invoice\\s*date\\s*[:#]?\\s*(20\\d{2}[./-]\\d{1,2}[./-]\\d{1,2})"
  );
  private static final Pattern ENGLISH_AMOUNT = Pattern.compile(
    "(?i)(?:total|amount)\\s*[:#]?\\s*[$]?\\s*([0-9][0-9,]*\\.[0-9]{2})"
  );
  private static final Pattern ENGLISH_INVOICE_CODE = Pattern.compile(
    "(?i)invoice\\s*code\\s*[:#]?\\s*([0-9]{10,12})"
  );
  private static final Pattern ENGLISH_SELLER = Pattern.compile(
    "(?i)seller(?:\\s*name)?\\s*[:#]?\\s*([^\\r\\n]{2,200})"
  );
  private static final Pattern ENGLISH_BUYER = Pattern.compile(
    "(?i)buyer(?:\\s*name)?\\s*[:#]?\\s*([^\\r\\n]{2,200})"
  );
  private final JdbcTemplate jdbc;
  private final LocalAttachmentStorage storage;
  private final ObjectMapper json;
  private final String executable, language;
  private final Duration timeout;
  private final int maxOutput;
  private final TransactionTemplate transactions;

  public ReceiptOcrService(
    JdbcTemplate jdbc,
    LocalAttachmentStorage storage,
    ObjectMapper json,
    PlatformTransactionManager transactionManager,
    @Value("${app.ocr.executable:tesseract}") String executable,
    @Value("${app.ocr.language:chi_sim+eng}") String language,
    @Value("${app.ocr.timeout:30s}") Duration timeout,
    @Value("${app.ocr.max-output-chars:20000}") int maxOutput
  ) {
    this.jdbc = jdbc;
    this.storage = storage;
    this.json = json;
    this.executable = executable;
    this.language = language;
    this.timeout = timeout;
    this.maxOutput = maxOutput;
    this.transactions = new TransactionTemplate(transactionManager);
  }

  @Transactional
  public ReceiptOcrModels.View request(
    long actorId,
    long applicationId,
    long attachmentId
  ) {
    Receipt receipt = receipt(actorId, applicationId, attachmentId, true);
    Integer attempt = jdbc.queryForObject(
      "SELECT COALESCE(MAX(attempt_no),0)+1 FROM receipt_ocr_jobs WHERE attachment_id=?",
      Integer.class,
      attachmentId
    );
    jdbc.update(
      """
      INSERT INTO receipt_ocr_jobs(attachment_id,requested_by,attachment_sha256,attempt_no,status)
      VALUES(?,?,?,?,'OCR_PENDING')
      """,
      attachmentId,
      actorId,
      receipt.sha,
      attempt
    );
    Long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    return get(actorId, applicationId, id);
  }

  @Transactional(readOnly = true)
  public ReceiptOcrModels.View get(long actorId, long applicationId, long id) {
    var rows = jdbc.query(
      """
      SELECT j.* FROM receipt_ocr_jobs j
      JOIN item_receipts r ON r.attachment_id=j.attachment_id
      WHERE j.id=? AND j.requested_by=? AND r.reimbursement_id=?
      """,
      (rs, n) -> view(rs),
      id,
      actorId,
      applicationId
    );
    if (rows.isEmpty()) throw fail(Reason.NOT_FOUND, "OCR job was not found");
    return rows.getFirst();
  }

  @Transactional
  public ReceiptOcrModels.View confirm(
    long actorId,
    long applicationId,
    long id,
    ReceiptOcrModels.Confirm command
  ) {
    Map<String, Object> confirmed = normalize(command);
    var rows = jdbc.query(
      "SELECT j.id,j.attachment_id,j.attachment_sha256,r.reimbursement_id " +
        "FROM receipt_ocr_jobs j " +
        "JOIN item_receipts r ON r.attachment_id=j.attachment_id " +
        "WHERE j.id=? AND j.requested_by=? " +
        "AND j.status='OCR_REVIEW_REQUIRED' FOR UPDATE",
      (rs, n) ->
        new ConfirmTarget(
          rs.getLong(1),
          rs.getLong(2),
          rs.getString(3),
          rs.getLong(4)
        ),
      id,
      actorId
    );
    if (rows.isEmpty()) throw fail(
      Reason.STATE_CONFLICT,
      "OCR job is not awaiting review"
    );
    var target = rows.getFirst();
    if (target.applicationId != applicationId) throw fail(
      Reason.NOT_FOUND,
      "OCR job was not found for this application"
    );
    Receipt receipt = receipt(
      actorId,
      target.applicationId,
      target.attachmentId,
      true
    );
    if (!receipt.sha.equals(target.sha)) throw fail(
      Reason.STATE_CONFLICT,
      "attachment changed after OCR"
    );
    String normalized = (String) confirmed.get("receiptNo");
    Map<String, Object> extracted = jdbc.queryForObject(
      "SELECT extracted_fields FROM receipt_ocr_jobs WHERE id=?",
      (rs, row) -> read(rs.getString(1)),
      id
    );
    var modified = new ArrayList<String>();
    for (String key : List.of(
      "receiptNo",
      "invoiceDate",
      "amount",
      "invoiceCode",
      "sellerName",
      "buyerName"
    ))
      if (
        !java.util.Objects.equals(extracted.get(key), confirmed.get(key))
      ) modified.add(key);
    confirmed.put("modifiedFields", modified);
    jdbc.update(
      "UPDATE item_receipts SET receipt_no=? WHERE reimbursement_id=? AND attachment_id=?",
      normalized,
      target.applicationId,
      target.attachmentId
    );
    jdbc.update(
      "UPDATE receipt_ocr_jobs SET status='CONFIRMED',confirmed_fields=CAST(? AS JSON),confirmed_by=?,confirmed_at=UTC_TIMESTAMP(3) WHERE id=? AND status='OCR_REVIEW_REQUIRED'",
      write(confirmed),
      actorId,
      id
    );
    return get(actorId, applicationId, id);
  }

  @Transactional
  public ReceiptOcrModels.View reject(
    long actorId,
    long applicationId,
    long id
  ) {
    int changed = jdbc.update(
      """
      UPDATE receipt_ocr_jobs j JOIN item_receipts r ON r.attachment_id=j.attachment_id
      SET j.status='REJECTED' WHERE j.id=? AND j.requested_by=? AND r.reimbursement_id=?
        AND j.status='OCR_REVIEW_REQUIRED'
      """,
      id,
      actorId,
      applicationId
    );
    if (changed != 1) throw fail(
      Reason.STATE_CONFLICT,
      "OCR job is not awaiting review"
    );
    return get(actorId, applicationId, id);
  }

  @Scheduled(fixedDelayString = "${app.ocr.scan-delay-ms:2000}")
  public void processPending() {
    List<Long> ids = transactions.execute(status -> claim());
    if (ids != null) for (Long id : ids) process(id);
  }

  private List<Long> claim() {
    var ids = jdbc.queryForList(
      "SELECT id FROM receipt_ocr_jobs WHERE status='OCR_PENDING' ORDER BY requested_at,id LIMIT 5 FOR UPDATE SKIP LOCKED",
      Long.class
    );
    for (Long id : ids)
      jdbc.update(
        "UPDATE receipt_ocr_jobs SET status='OCR_PROCESSING',started_at=UTC_TIMESTAMP(3) WHERE id=? AND status='OCR_PENDING'",
        id
      );
    return ids;
  }

  void process(long id) {
    try {
      var source = jdbc.queryForObject(
        "SELECT a.storage_key,a.mime_type FROM receipt_ocr_jobs j JOIN attachments a ON a.id=j.attachment_id WHERE j.id=?",
        (rs, n) -> new Source(rs.getString(1), rs.getString(2)),
        id
      );
      Path input = storage.path(source.key);
      Path temp = null;
      try {
        if ("application/pdf".equals(source.mime)) {
          temp = Files.createTempDirectory("approval-ocr-");
          Path base = temp.resolve("page");
          run(
            List.of(
              "pdftoppm",
              "-f",
              "1",
              "-singlefile",
              "-png",
              input.toString(),
              base.toString()
            ),
            4096
          );
          input = temp.resolve("page.png");
        }
        String version = run(List.of(executable, "--version"), 512)
          .lines()
          .findFirst()
          .orElse("unknown");
        String text = run(
          List.of(executable, input.toString(), "stdout", "-l", language),
          maxOutput
        );
        var fields = extract(text);
        var confidence = new LinkedHashMap<String, Object>();
        for (String key : List.of(
          "receiptNo",
          "invoiceDate",
          "amount",
          "invoiceCode",
          "sellerName",
          "buyerName"
        ))
          confidence.put(
            key,
            fields.containsKey(key) ? "TEXT_PATTERN_MATCH" : "NOT_FOUND"
          );
        jdbc.update(
          "UPDATE receipt_ocr_jobs SET status='OCR_REVIEW_REQUIRED'," +
            "engine_name='Tesseract',engine_version=?," +
            "extracted_fields=CAST(? AS JSON),confidence_fields=CAST(? AS JSON)," +
            "recognized_at=UTC_TIMESTAMP(3),error_code=NULL " +
            "WHERE id=? AND status='OCR_PROCESSING'",
          version,
          write(fields),
          write(confidence),
          id
        );
      } finally {
        if (temp != null) {
          try (var paths = Files.walk(temp)) {
            paths
              .sorted(java.util.Comparator.reverseOrder())
              .forEach(p -> {
                try {
                  Files.deleteIfExists(p);
                } catch (java.io.IOException exception) {
                  log.debug("Unable to remove temporary OCR file {}", p, exception);
                }
              });
          }
        }
      }
    } catch (Exception ex) {
      jdbc.update(
        "UPDATE receipt_ocr_jobs SET status='OCR_FAILED',error_code=? WHERE id=? AND status='OCR_PROCESSING'",
        errorCode(ex),
        id
      );
    }
  }

  private String run(List<String> command, int limit) throws Exception {
    Process process = new ProcessBuilder(command)
      .redirectErrorStream(true)
      .start();
    var outputTask = new java.util.concurrent.FutureTask<>(() ->
      process.getInputStream().readNBytes(limit + 1)
    );
    Thread.startVirtualThread(outputTask);
    boolean finished = process.waitFor(
      timeout.toMillis(),
      TimeUnit.MILLISECONDS
    );
    if (!finished) {
      process.destroyForcibly();
      outputTask.cancel(true);
      throw new java.util.concurrent.TimeoutException("OCR process timed out");
    }
    byte[] bytes = outputTask.get(5, TimeUnit.SECONDS);
    if (bytes.length > limit) throw new IllegalStateException(
      "OCR output limit exceeded"
    );
    String output = new String(bytes, StandardCharsets.UTF_8);
    if (process.exitValue() != 0) throw new IllegalStateException(
      "OCR process failed with exit " + process.exitValue()
    );
    return output;
  }

  private Receipt receipt(
    long actor,
    long application,
    long attachment,
    boolean lock
  ) {
    var rows = jdbc.query(
      """
        SELECT a.sha256 FROM applications app JOIN item_receipts r ON r.reimbursement_id=app.id
        JOIN attachments a ON a.id=r.attachment_id
        WHERE app.id=? AND app.applicant_id=? AND app.application_type='REIMBURSEMENT'
          AND app.status='DRAFT' AND r.attachment_id=?
        """ +
        (lock ? " FOR UPDATE" : ""),
      (rs, n) -> new Receipt(rs.getString(1)),
      application,
      actor,
      attachment
    );
    if (rows.isEmpty()) throw fail(
      Reason.ACCESS_DENIED,
      "receipt OCR requires the owner's draft reimbursement attachment"
    );
    return rows.getFirst();
  }

  private ReceiptOcrModels.View view(java.sql.ResultSet rs)
    throws java.sql.SQLException {
    return new ReceiptOcrModels.View(
      rs.getLong("id"),
      rs.getLong("attachment_id"),
      rs.getString("status"),
      read(rs.getString("extracted_fields")),
      read(rs.getString("confirmed_fields")),
      rs.getString("error_code"),
      instant(rs.getTimestamp("requested_at")),
      instant(rs.getTimestamp("recognized_at")),
      instant(rs.getTimestamp("confirmed_at"))
    );
  }

  private Map<String, Object> read(String value) {
    try {
      return value == null
        ? Map.of()
        : json.readValue(value, new TypeReference<>() {});
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private String write(Object value) {
    try {
      return json.writeValueAsString(value);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static LinkedHashMap<String, Object> extract(String text) {
    var fields = new LinkedHashMap<String, Object>();
    match(fields, "receiptNo", RECEIPT_NUMBER, text);
    match(fields, "invoiceDate", INVOICE_DATE, text);
    match(fields, "amount", AMOUNT, text);
    match(fields, "invoiceCode", INVOICE_CODE, text);
    match(fields, "sellerName", SELLER, text);
    match(fields, "buyerName", BUYER, text);
    match(fields, "receiptNo", ENGLISH_RECEIPT_NUMBER, text);
    matchIfAbsent(fields, "invoiceDate", ENGLISH_INVOICE_DATE, text);
    matchIfAbsent(fields, "amount", ENGLISH_AMOUNT, text);
    matchIfAbsent(fields, "invoiceCode", ENGLISH_INVOICE_CODE, text);
    matchIfAbsent(fields, "sellerName", ENGLISH_SELLER, text);
    matchIfAbsent(fields, "buyerName", ENGLISH_BUYER, text);
    fields.put("textPreview", text.substring(0, Math.min(text.length(), 1000)));
    return fields;
  }

  private static void match(
    Map<String, Object> fields,
    String key,
    Pattern pattern,
    String text
  ) {
    var match = pattern.matcher(text);
    if (match.find()) fields.put(key, match.group(1).trim());
  }

  private static void matchIfAbsent(
    Map<String, Object> fields,
    String key,
    Pattern pattern,
    String text
  ) {
    if (!fields.containsKey(key)) match(fields, key, pattern, text);
  }

  static Map<String, Object> normalize(ReceiptOcrModels.Confirm command) {
    if (
      command == null ||
      command.receiptNo() == null ||
      command.receiptNo().isBlank()
    ) throw fail(Reason.INVALID_REQUEST, "receipt number is invalid");
    var values = new LinkedHashMap<String, Object>();
    values.put("receiptNo", command.receiptNo().trim());
    optional(values, "invoiceDate", command.invoiceDate(), 32);
    optional(values, "amount", command.amount(), 32);
    optional(values, "invoiceCode", command.invoiceCode(), 64);
    optional(values, "sellerName", command.sellerName(), 200);
    optional(values, "buyerName", command.buyerName(), 200);
    if (values.containsKey("invoiceDate")) try {
      LocalDate.parse(normalizeDate((String) values.get("invoiceDate")));
    } catch (Exception ex) {
      throw fail(
        Reason.INVALID_REQUEST,
        "invoice date must be a valid ISO date"
      );
    }
    if (values.containsKey("amount")) try {
      if (
        new BigDecimal(
          ((String) values.get("amount")).replace(",", "")
        ).signum() <
        0
      ) throw new Exception();
    } catch (Exception ex) {
      throw fail(
        Reason.INVALID_REQUEST,
        "amount must be a non-negative decimal"
      );
    }
    return values;
  }

  private static void optional(
    Map<String, Object> values,
    String key,
    String value,
    int max
  ) {
    if (value != null && !value.isBlank()) {
      String normalized = value.trim();
      if (normalized.length() > max) throw fail(
        Reason.INVALID_REQUEST,
        key + " is too long"
      );
      values.put(key, normalized);
    }
  }

  private static String normalizeDate(String value) {
    return value
      .replace('年', '-')
      .replace('月', '-')
      .replace("日", "")
      .replace('/', '-')
      .replace('.', '-');
  }

  private static Instant instant(Timestamp value) {
    return value == null ? null : value.toInstant();
  }

  private static String errorCode(Exception ex) {
    return ex instanceof java.util.concurrent.TimeoutException
      ? "OCR_TIMEOUT"
      : ex instanceof java.io.IOException
        ? "OCR_ENGINE_UNAVAILABLE"
        : "OCR_PROCESSING_FAILED";
  }

  private static ReceiptOcrException fail(Reason r, String m) {
    return new ReceiptOcrException(r, m);
  }

  private record Receipt(String sha) {}

  private record Source(String key, String mime) {}

  private record ConfirmTarget(
    long id,
    long attachmentId,
    String sha,
    long applicationId
  ) {}
}
