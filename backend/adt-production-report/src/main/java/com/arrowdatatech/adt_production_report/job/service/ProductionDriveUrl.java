package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import java.net.URI;

/** Store external sharing URLs only; never fetch or proxy Drive content. */
public final class ProductionDriveUrl {
    private ProductionDriveUrl() {}

    public static String validate(String value) {
        String url = value == null ? "" : value.strip();
        if (url.isEmpty() || url.length() > 4096 || url.indexOf('\\') >= 0
                || url.codePoints().anyMatch(Character::isISOControl)) {
            throw invalid();
        }
        try {
            URI uri = URI.create(url);
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || !"drive.google.com".equalsIgnoreCase(uri.getHost())
                    || uri.getRawUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)
                    || uri.getRawPath() == null || uri.getRawPath().length() <= 1) {
                throw invalid();
            }
            return url;
        } catch (IllegalArgumentException ex) {
            throw invalid();
        }
    }

    private static BadRequestException invalid() {
        return new BadRequestException("Enter a valid HTTPS Google Drive folder or file sharing link.");
    }
}
