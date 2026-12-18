package vn.edu.fpt.beefcare.service.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import vn.edu.fpt.beefcare.domain.enumeration.BirthDateAccuracy;
import vn.edu.fpt.beefcare.domain.enumeration.Sex;
import vn.edu.fpt.beefcare.domain.enumeration.WeightBasis;

/** Request bodies of the entry voucher commands. */
public final class EntryActionRequests {

    private EntryActionRequests() {}

    /** Post: optional optimistic version of the draft the form was loaded with; printQr is echoed back for the client. */
    public record PostRequest(Integer expectedVersion, Boolean printQr) {}

    public record VoidRequest(@NotBlank @Size(max = 500) String reason, Integer expectedVersion) {}

    public record DiedBeforeRegistrationRequest(
        @io.swagger.v3.oas.annotations.media.Schema(requiredMode = io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED)
        @NotBlank @Size(min = 1, max = 500) String reason
    ) {}


    /** Correct only the selected cattle on a posted voucher. */
    public record CorrectEntryRequest(
        @NotBlank @Size(max = 500) String reason,
        Integer expectedVersion,
        Integer voucherVersion,
        @NotNull @Valid Changes changes
    ) {}

    public record Changes(
        // Bind legacy header fields so a mixed payload is rejected atomically instead of partially applied.
        @Schema(hidden = true) LocalDate entryDate,
        @Schema(hidden = true) Long sellerId,
        @Schema(hidden = true) String quarantineCertNo,
        @Schema(hidden = true) String vehiclePlate,
        @DecimalMin("1") @DecimalMax("1500") BigDecimal entryWeightKg,
        WeightBasis weightBasis,
        @PositiveOrZero Long unitPrice,
        Long breedId,
        Sex sex,
        LocalDate birthDate,
        BirthDateAccuracy birthDateAccuracy,
        Integer ageMonths,
        @Valid EntryLineRequest.VaccinationDeclaration vaccination,
        @Valid EntryLineRequest.DiseaseDeclaration disease,
        @Valid EntryLineRequest.ReproductionDeclaration reproduction
    ) {}
}
