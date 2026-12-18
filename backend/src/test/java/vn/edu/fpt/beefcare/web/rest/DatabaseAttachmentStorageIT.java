package vn.edu.fpt.beefcare.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.edu.fpt.beefcare.ServiceIntegrationTest;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.FeedItem;
import vn.edu.fpt.beefcare.domain.TradingPartner;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.service.AttachmentStorage;
import vn.edu.fpt.beefcare.service.DatabaseAttachmentStorage;
import vn.edu.fpt.beefcare.service.DomainException;
import vn.edu.fpt.beefcare.service.FeedManagementService;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.CreateReceiptRequest;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.ReceiptLineRequest;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.ReceiptView;
import vn.edu.fpt.beefcare.support.DomainTestSupport;

/**
 * Verifies production database-backed attachment storage ({@code beefcare.attachments.storage=database}) over real HTTP
 * transactions for both cattle photos and feed receipt documents.
 */
@ServiceIntegrationTest
@TestPropertySource(
    properties = {
        "beefcare.attachments.storage=database",
        "spring.datasource.url=jdbc:h2:mem:database-attachment-storage;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1",
    }
)
class DatabaseAttachmentStorageIT extends DomainTestSupport {

    private static final byte[] JPEG = {
        (byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xe0, 0, 16, 'J', 'F', 'I', 'F', 0, 1, 1, 0, 0, 1, 0, 1, 0, 0, (byte) 0xff, (byte) 0xd9
    };
    private static final byte[] PDF = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF\n".getBytes(StandardCharsets.ISO_8859_1);

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;
    @Autowired AttachmentStorage storage;
    @Autowired FeedManagementService feedService;
    @Autowired PlatformTransactionManager transactionManager;

    private <T> T inTx(java.util.function.Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> work.get());
    }

    @Test
    void uploadsReadsAndRemovesCattlePhotoUsingDatabaseBlobStorage() throws Exception {
        assertThat(storage).isInstanceOf(DatabaseAttachmentStorage.class);
        assertThatThrownBy(() -> storage.open("../../etc/passwd.jpg")).isInstanceOf(DomainException.class);
        String missingKey = "ab/" + UUID.randomUUID() + ".jpg";
        assertThatThrownBy(() -> storage.open(missingKey)).isInstanceOf(NoSuchFileException.class);

        record Fixture(Long farmId, String ownerEmail, Long cattleId, Integer version) {}
        Fixture f = inTx(() -> {
            Farm farm = farm();
            AppUser owner = memberWithRole(farm, FarmRole.OWNER);
            Cattle cow = cattle(farm, breed(farm), purpose(farm, vn.edu.fpt.beefcare.domain.enumeration.PurposeType.FATTENING), vn.edu.fpt.beefcare.domain.enumeration.Sex.MALE, vn.edu.fpt.beefcare.domain.enumeration.LifeStage.ADULT);
            return new Fixture(farm.getId(), owner.getEmail(), cow.getId(), cow.getVersion());
        });

        MvcResult uploadResult = mvc.perform(
                multipart("/api/farms/{farmId}/cattle/{cattleId}/photo", f.farmId(), f.cattleId())
                    .file(new MockMultipartFile("file", "bo-nhan-dien.jpg", "image/jpeg", JPEG))
                    .param("expectedVersion", String.valueOf(f.version()))
                    .with(SecurityMockMvcRequestPostProcessors.user(f.ownerEmail()))
                    .with(csrf())
                    .header("Idempotency-Key", UUID.randomUUID().toString())
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.contentType").value("image/jpeg"))
            .andExpect(jsonPath("$.fileSize").value(JPEG.length))
            .andExpect(jsonPath("$.originalFilename").value("bo-nhan-dien.jpg"))
            .andReturn();

        long attachmentId = om.readTree(uploadResult.getResponse().getContentAsString()).path("id").asLong();

        MvcResult profileResult = mvc.perform(
                get("/api/farms/{farmId}/cattle/{cattleId}", f.farmId(), f.cattleId())
                    .with(SecurityMockMvcRequestPostProcessors.user(f.ownerEmail()))
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.photoUrl").value("/api/farms/" + f.farmId() + "/attachments/" + attachmentId))
            .andReturn();

        int nextVersion = om.readTree(profileResult.getResponse().getContentAsString()).path("version").asInt();

        MvcResult readResult = mvc.perform(
                get("/api/farms/{farmId}/attachments/{attachmentId}", f.farmId(), attachmentId)
                    .with(SecurityMockMvcRequestPostProcessors.user(f.ownerEmail()))
            )
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Type", "image/jpeg"))
            .andReturn();
        assertThat(readResult.getResponse().getContentAsByteArray()).isEqualTo(JPEG);

        mvc.perform(
                delete("/api/farms/{farmId}/cattle/{cattleId}/photo", f.farmId(), f.cattleId())
                    .param("expectedVersion", String.valueOf(nextVersion))
                    .with(SecurityMockMvcRequestPostProcessors.user(f.ownerEmail()))
                    .with(csrf())
                    .header("Idempotency-Key", UUID.randomUUID().toString())
            )
            .andExpect(status().isOk());

        mvc.perform(
                get("/api/farms/{farmId}/attachments/{attachmentId}", f.farmId(), attachmentId)
                    .with(SecurityMockMvcRequestPostProcessors.user(f.ownerEmail()))
            )
            .andExpect(status().isNotFound());
    }

    @Test
    void uploadsAndDownloadsFeedReceiptAttachmentUsingDatabaseBlobStorage() throws Exception {
        record Fixture(Long farmId, String managerEmail, Long receiptId) {}
        Fixture f = inTx(() -> {
            Farm farm = farm();
            AppUser manager = memberWithRole(farm, FarmRole.MANAGER);
            FeedItem hay = new FeedItem();
            hay.setFarm(farm);
            hay.setCode("TA-" + next());
            hay.setName("Cỏ khô");
            hay.setFeedGroup("DRY_ROUGHAGE");
            hay.setOnHandKg(BigDecimal.ZERO.setScale(3));
            hay.setAvgUnitCost(BigDecimal.ZERO.setScale(2));
            hay.setAvailable(true);
            save(hay);
            TradingPartner supplier = partner(farm, manager, false, false);
            supplier.setSupplier(true);
            save(supplier);
            actAs(manager);
            ReceiptView draft = feedService.createReceipt(
                farm.getId(),
                new CreateReceiptRequest(TODAY, supplier.getId(), "HD-DB-1", "Manager", null, null, 0L,
                    List.of(new ReceiptLineRequest(hay.getId(), null, null, BigDecimal.TEN, "kg", 2000L)), false),
                false
            );
            return new Fixture(farm.getId(), manager.getEmail(), draft.id());
        });

        MvcResult uploadResult = mvc.perform(
                multipart("/api/farms/{farmId}/feed/receipts/{receiptId}/attachments", f.farmId(), f.receiptId())
                    .file(new MockMultipartFile("file", "hoa-don.pdf", "application/pdf", PDF))
                    .with(SecurityMockMvcRequestPostProcessors.user(f.managerEmail()))
                    .with(csrf())
                    .header("Idempotency-Key", UUID.randomUUID().toString())
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.contentType").value("application/pdf"))
            .andReturn();

        long attachmentId = om.readTree(uploadResult.getResponse().getContentAsString()).path("id").asLong();

        MvcResult downloaded = mvc.perform(
                get("/api/farms/{farmId}/feed/receipts/{receiptId}/attachments/{attachmentId}", f.farmId(), f.receiptId(), attachmentId)
                    .with(SecurityMockMvcRequestPostProcessors.user(f.managerEmail()))
            )
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Type", "application/pdf"))
            .andReturn();
        assertThat(downloaded.getResponse().getContentAsByteArray()).isEqualTo(PDF);
    }
}
