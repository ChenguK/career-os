package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.materials.CareerMaterial;

import java.util.*;

final class MaterialFileCompatibility {
    private MaterialFileCompatibility() {}

    static boolean accepts(String accept, String filename, String mime) {
        if (accept == null || accept.isBlank()) {
            return true;
        }
        if (filename == null || mime == null) {
            return false;
        }
        String name = filename.toLowerCase(Locale.ROOT), type = mime.toLowerCase(Locale.ROOT);
        return Arrays.stream(accept.toLowerCase(Locale.ROOT).split(","))
                .map(String::trim)
                .anyMatch(
                        token ->
                                !token.isEmpty()
                                        && (token.startsWith(".")
                                                ? name.endsWith(token)
                                                : token.endsWith("/*")
                                                        ? type.startsWith(
                                                                token.substring(
                                                                        0, token.length() - 1))
                                                        : token.equals(type)));
    }

    static void require(ObservedMaterialRequirement field, CareerMaterial material) {
        if (!field.getMaterialType().name().equals(material.getMaterialType().name())
                || !accepts(
                        field.getAcceptTypes(),
                        material.getOriginalFilename(),
                        material.getMimeType())) {
            throw new BusinessValidationException(
                    "Material type or file format is incompatible with the observed upload control");
        }
    }
}
