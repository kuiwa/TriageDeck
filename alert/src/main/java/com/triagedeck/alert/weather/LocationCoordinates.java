package com.triagedeck.alert.weather;

/**
 * 城市经纬度（Open-Meteo 采集必需）。来源二选一：注册时显式提供，或 {@code app.weather.coordinates} 配置。
 * 构造即校验范围，非法值直接拒绝，避免带病采集。
 */
public record LocationCoordinates(double latitude, double longitude) {

    public LocationCoordinates {
        if (latitude < -90 || latitude > 90) {
            throw new IllegalArgumentException("latitude 必须在 -90 到 90 之间: " + latitude);
        }
        if (longitude < -180 || longitude > 180) {
            throw new IllegalArgumentException("longitude 必须在 -180 到 180 之间: " + longitude);
        }
    }
}
