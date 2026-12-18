package vn.edu.fpt.beefcare.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.edu.fpt.beefcare.ServiceIntegrationTest;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.FeedItem;
import vn.edu.fpt.beefcare.domain.TradingPartner;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.repository.FeedItemRepository;
import vn.edu.fpt.beefcare.support.DomainTestSupport;

/**
 * HTTP round-trip tests for feed receipt create, draft update, attachment upload, and stock posting (SCR-79).
 * Intentionally runs without a test-level transaction so each MockMvc request commits like production.
 */
@ServiceIntegrationTest
class FeedReceiptResourceIT extends DomainTestSupport {

    private static final byte[] PDF = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF\n".getBytes(StandardCharsets.ISO_8859_1);

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired FeedItemRepository feedItemRepository;

    private record Fixture(Long farmId, String ownerEmail, String managerEmail, Long hayId, Long concentrateId, Long supplierId) {}

    private Fixture createFixture() {
        return inTx(() -> {
            Farm farm = farm();
            AppUser owner = memberWithRole(farm, FarmRole.OWNER);
            AppUser manager = memberWithRole(farm, FarmRole.MANAGER);

            FeedItem hay = new FeedItem();
            hay.setFarm(farm);
            hay.setCode("TA-01");
            hay.setName("Cỏ voi tươi");
            hay.setFeedGroup("GREEN_ROUGHAGE");
            hay.setPurchaseUnit("kg");
            hay.setKgPerPurchaseUnit(BigDecimal.ONE);
            hay.setStockUnit("kg");
            hay.setOnHandKg(BigDecimal.ZERO.setScale(3));
            hay.setAvgUnitCost(BigDecimal.ZERO.setScale(2));
            hay.setAvailable(true);
            save(hay);

            FeedItem concentrate = new FeedItem();
            concentrate.setFarm(farm);
            concentrate.setCode("TA-05");
            concentrate.setName("Cám hỗn hợp bò thịt");
            concentrate.setFeedGroup("CONCENTRATE");
            concentrate.setPurchaseUnit("bao");
            concentrate.setKgPerPurchaseUnit(new BigDecimal("25.000"));
            concentrate.setStockUnit("kg");
            concentrate.setOnHandKg(BigDecimal.ZERO.setScale(3));
            concentrate.setAvgUnitCost(BigDecimal.ZERO.setScale(2));
            concentrate.setAvailable(true);
            save(concentrate);

            TradingPartner supplier = partner(farm, owner, false, false);
            supplier.setSupplier(true);
            save(supplier);

            return new Fixture(farm.getId(), owner.getEmail(), manager.getEmail(), hay.getId(), concentrate.getId(), supplier.getId());
        });
    }

    private <T> T inTx(java.util.function.Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> work.get());
    }

    @Test
    void createAndPostReceiptWithZeroPaymentCommitsAndUpdatesStock() throws Exception {
        Fixture f = createFixture();
        String body = """
            {
              "receiptDate": "%s",
              "supplierId": %d,
              "invoiceNumber": null,
              "receivedBy": "Manager",
              "storageLocation": null,
              "note": null,
              "transportFee": 0,
              "amountPaid": 0,
              "method": null,
              "paymentDate": null,
              "paymentDueDate": null,
              "lines": [
                {
                  "feedItemId": %d,
                  "lotNumber": null,
                  "expiryDate": null,
                  "quantityPurchase": 2,
                  "purchaseUnit": "bao",
                  "unitPrice": 350000
                }
              ],
              "postNow": true
            }
            """.formatted(TODAY, f.supplierId(), f.concentrateId());

        String key = UUID.randomUUID().toString();
        MvcResult result = mvc.perform(
                post("/api/farms/{farmId}/feed/receipts", f.farmId())
                    .with(SecurityMockMvcRequestPostProcessors.user(f.ownerEmail()))
                    .with(csrf())
                    .header("Idempotency-Key", key)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("POSTED"))
            .andExpect(jsonPath("$.totalPayable").value(700000))
            .andExpect(jsonPath("$.amountPaid").value(0))
            .andExpect(jsonPath("$.outstandingAmount").value(700000))
            .andExpect(jsonPath("$.lines[0].kgReceived").value(50.0))
            .andReturn();

        JsonNode created = om.readTree(result.getResponse().getContentAsString());

        // Replaying the same key returns the same committed receipt without double-counting stock.
        mvc.perform(
                post("/api/farms/{farmId}/feed/receipts", f.farmId())
                    .with(SecurityMockMvcRequestPostProcessors.user(f.ownerEmail()))
                    .with(csrf())
                    .header("Idempotency-Key", key)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(created.path("id").asLong()));

        FeedItem reloaded = inTx(() -> feedItemRepository.findByIdAndFarm_Id(f.concentrateId(), f.farmId()).orElseThrow());
        assertThat(reloaded.getOnHandKg()).isEqualByComparingTo("50.000");
        assertThat(reloaded.getAvgUnitCost()).isEqualByComparingTo("14000.00");
    }

    @Test
    void createAndPostReceiptWithInitialPaymentCommitsPaymentAndStock() throws Exception {
        Fixture f = createFixture();
        String body = """
            {
              "receiptDate": "%s",
              "supplierId": %d,
              "invoiceNumber": "HD-001",
              "receivedBy": "Manager",
              "storageLocation": "Kho 1",
              "note": "Nhập lần 1",
              "transportFee": 50000,
              "amountPaid": 200000,
              "method": "CASH",
              "paymentDate": "%s",
              "paymentDueDate": "%s",
              "lines": [
                {
                  "feedItemId": %d,
                  "lotNumber": "LO-1",
                  "expiryDate": "%s",
                  "quantityPurchase": 100,
                  "purchaseUnit": "kg",
                  "unitPrice": 3000
                }
              ],
              "postNow": true
            }
            """.formatted(TODAY, f.supplierId(), TODAY, TODAY.plusDays(14), f.hayId(), TODAY.plusMonths(3));

        MvcResult result = mvc.perform(
                post("/api/farms/{farmId}/feed/receipts", f.farmId())
                    .with(SecurityMockMvcRequestPostProcessors.user(f.managerEmail()))
                    .with(csrf())
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("POSTED"))
            .andExpect(jsonPath("$.totalPayable").value(350000))
            .andExpect(jsonPath("$.amountPaid").value(200000))
            .andExpect(jsonPath("$.outstandingAmount").value(150000))
            .andReturn();

        long receiptId = om.readTree(result.getResponse().getContentAsString()).path("id").asLong();
        mvc.perform(
                get("/api/farms/{farmId}/feed/receipts/{receiptId}", f.farmId(), receiptId)
                    .with(SecurityMockMvcRequestPostProcessors.user(f.managerEmail()))
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("POSTED"))
            .andExpect(jsonPath("$.amountPaid").value(200000));

        FeedItem reloaded = inTx(() -> feedItemRepository.findByIdAndFarm_Id(f.hayId(), f.farmId()).orElseThrow());
        assertThat(reloaded.getOnHandKg()).isEqualByComparingTo("100.000");
    }

    @Test
    void createDraftUploadAttachmentUpdateDraftAndPostOverHttpCommitsCleanly() throws Exception {
        Fixture f = createFixture();
        String createBody = """
            {
              "receiptDate": "%s",
              "supplierId": %d,
              "invoiceNumber": null,
              "receivedBy": null,
              "storageLocation": null,
              "note": null,
              "transportFee": 0,
              "amountPaid": 0,
              "method": null,
              "paymentDate": null,
              "paymentDueDate": null,
              "lines": [
                {
                  "feedItemId": %d,
                  "lotNumber": null,
                  "expiryDate": null,
                  "quantityPurchase": 10,
                  "purchaseUnit": "kg",
                  "unitPrice": 2000
                }
              ],
              "postNow": false
            }
            """.formatted(TODAY, f.supplierId(), f.hayId());

        MvcResult draftResult = mvc.perform(
                post("/api/farms/{farmId}/feed/receipts", f.farmId())
                    .with(SecurityMockMvcRequestPostProcessors.user(f.ownerEmail()))
                    .with(csrf())
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(createBody)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("DRAFT"))
            .andReturn();

        JsonNode draftJson = om.readTree(draftResult.getResponse().getContentAsString());
        long receiptId = draftJson.path("id").asLong();
        int version = draftJson.path("version").asInt();

        mvc.perform(
                multipart("/api/farms/{farmId}/feed/receipts/{receiptId}/attachments", f.farmId(), receiptId)
                    .file(new MockMultipartFile("file", "hoa-don.pdf", "application/pdf", PDF))
                    .with(SecurityMockMvcRequestPostProcessors.user(f.ownerEmail()))
                    .with(csrf())
                    .header("Idempotency-Key", UUID.randomUUID().toString())
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.originalFilename").value("hoa-don.pdf"));

        String updateBody = """
            {
              "expectedVersion": %d,
              "receiptDate": "%s",
              "supplierId": %d,
              "invoiceNumber": "HD-2",
              "receivedBy": "Owner",
              "storageLocation": "Kho B",
              "note": "Đã sửa",
              "transportFee": 0,
              "amountPaid": 0,
              "method": null,
              "paymentDate": null,
              "paymentDueDate": null,
              "lines": [
                {
                  "feedItemId": %d,
                  "lotNumber": null,
                  "expiryDate": null,
                  "quantityPurchase": 15,
                  "purchaseUnit": "kg",
                  "unitPrice": 2000
                }
              ]
            }
            """.formatted(version, TODAY, f.supplierId(), f.hayId());

        MvcResult updatedResult = mvc.perform(
                put("/api/farms/{farmId}/feed/receipts/{receiptId}/draft", f.farmId(), receiptId)
                    .with(SecurityMockMvcRequestPostProcessors.user(f.ownerEmail()))
                    .with(csrf())
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(updateBody)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("DRAFT"))
            .andReturn();

        int updatedVersion = om.readTree(updatedResult.getResponse().getContentAsString()).path("version").asInt();

        mvc.perform(
                post("/api/farms/{farmId}/feed/receipts/{receiptId}/post", f.farmId(), receiptId)
                    .with(SecurityMockMvcRequestPostProcessors.user(f.ownerEmail()))
                    .with(csrf())
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"expectedVersion\":" + updatedVersion + "}")
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("POSTED"));

        FeedItem reloaded = inTx(() -> feedItemRepository.findByIdAndFarm_Id(f.hayId(), f.farmId()).orElseThrow());
        assertThat(reloaded.getOnHandKg()).isEqualByComparingTo("15.000");
    }

    @Test
    void createAndPostReceiptWithMultipleLotsOfSameFeedAggregatesStockAndCost() throws Exception {
        Fixture f = createFixture();
        String body = """
            {
              "receiptDate": "%s",
              "supplierId": %d,
              "invoiceNumber": "HD-MULTI",
              "receivedBy": "Manager",
              "storageLocation": "Kho 2",
              "note": "Hai lô cùng mặt hàng",
              "transportFee": 0,
              "amountPaid": 0,
              "method": null,
              "paymentDate": null,
              "paymentDueDate": null,
              "lines": [
                {
                  "feedItemId": %d,
                  "lotNumber": "LO-A",
                  "expiryDate": "%s",
                  "quantityPurchase": 1,
                  "purchaseUnit": "bao",
                  "unitPrice": 350000
                },
                {
                  "feedItemId": %d,
                  "lotNumber": "LO-B",
                  "expiryDate": "%s",
                  "quantityPurchase": 25,
                  "purchaseUnit": "kg",
                  "unitPrice": 15000
                }
              ],
              "postNow": true
            }
            """.formatted(TODAY, f.supplierId(), f.concentrateId(), TODAY.plusMonths(2), f.concentrateId(), TODAY.plusMonths(4));

        mvc.perform(
                post("/api/farms/{farmId}/feed/receipts", f.farmId())
                    .with(SecurityMockMvcRequestPostProcessors.user(f.ownerEmail()))
                    .with(csrf())
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body)
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("POSTED"))
            .andExpect(jsonPath("$.goodsAmount").value(725000))
            .andExpect(jsonPath("$.lines.length()").value(2));

        FeedItem reloaded = inTx(() -> feedItemRepository.findByIdAndFarm_Id(f.concentrateId(), f.farmId()).orElseThrow());
        assertThat(reloaded.getOnHandKg()).isEqualByComparingTo("50.000");
        assertThat(reloaded.getAvgUnitCost()).isEqualByComparingTo("14500.00");
    }
}
