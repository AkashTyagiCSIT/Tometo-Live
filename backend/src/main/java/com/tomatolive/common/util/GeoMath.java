package com.tomatolive.common.util;

import com.tomatolive.common.exception.ApiException;
import com.tomatolive.common.exception.ErrorCode;

public final class GeoMath {
    private static final double EARTH_RADIUS_KM = 6371.0088;
    public static final double DEFAULT_URBAN_ROAD_FACTOR = 1.30;

    private GeoMath() {}

    public static void validateCoordinates(double lat, double lng) {
        if (Double.isNaN(lat) || Double.isNaN(lng) || Double.isInfinite(lat) || Double.isInfinite(lng)
                || lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) {
            throw new ApiException(ErrorCode.INVALID_COORDINATES,
                    "Latitude must be in [-90, 90] and longitude in [-180, 180]");
        }
    }

    public static double haversineKm(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double rLat1 = Math.toRadians(lat1);
        double rLat2 = Math.toRadians(lat2);

        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(rLat1) * Math.cos(rLat2) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_KM * c;
    }

    public static double roadDistanceKm(double lat1, double lng1, double lat2, double lng2) {
        return haversineKm(lat1, lng1, lat2, lng2) * DEFAULT_URBAN_ROAD_FACTOR;
    }
}
