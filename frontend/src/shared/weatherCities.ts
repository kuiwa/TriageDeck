import type { Locale } from "./i18n/locales";

/**
 * 常见采集城市的固定坐标（任务 18）。
 *
 * `id` 是小写拼音/英文 slug：它会作为采集键写入注册表并出现在告警消息中，必须稳定；
 * 界面按当前语言显示 `labelZh` / `labelEn`。Open-Meteo 只使用经纬度，不使用名称。
 */
export interface CityPreset {
  id: string;
  labelZh: string;
  labelEn: string;
  latitude: number;
  longitude: number;
}

export const WEATHER_CITY_PRESETS: readonly CityPreset[] = [
  { id: "beijing", labelZh: "北京", labelEn: "Beijing", latitude: 39.9042, longitude: 116.4074 },
  { id: "shanghai", labelZh: "上海", labelEn: "Shanghai", latitude: 31.2304, longitude: 121.4737 },
  { id: "guangzhou", labelZh: "广州", labelEn: "Guangzhou", latitude: 23.1291, longitude: 113.2644 },
  { id: "shenzhen", labelZh: "深圳", labelEn: "Shenzhen", latitude: 22.5431, longitude: 114.0579 },
  { id: "chengdu", labelZh: "成都", labelEn: "Chengdu", latitude: 30.5728, longitude: 104.0668 },
  { id: "chongqing", labelZh: "重庆", labelEn: "Chongqing", latitude: 29.563, longitude: 106.5516 },
  { id: "hangzhou", labelZh: "杭州", labelEn: "Hangzhou", latitude: 30.2741, longitude: 120.1551 },
  { id: "nanjing", labelZh: "南京", labelEn: "Nanjing", latitude: 32.0603, longitude: 118.7969 },
  { id: "wuhan", labelZh: "武汉", labelEn: "Wuhan", latitude: 30.5928, longitude: 114.3055 },
  { id: "xian", labelZh: "西安", labelEn: "Xi'an", latitude: 34.3416, longitude: 108.9398 },
  { id: "tianjin", labelZh: "天津", labelEn: "Tianjin", latitude: 39.3434, longitude: 117.3616 },
  { id: "suzhou", labelZh: "苏州", labelEn: "Suzhou", latitude: 31.2989, longitude: 120.5853 },
  { id: "zhengzhou", labelZh: "郑州", labelEn: "Zhengzhou", latitude: 34.7466, longitude: 113.6254 },
  { id: "changsha", labelZh: "长沙", labelEn: "Changsha", latitude: 28.2282, longitude: 112.9388 },
  { id: "qingdao", labelZh: "青岛", labelEn: "Qingdao", latitude: 36.0671, longitude: 120.3826 },
  { id: "dalian", labelZh: "大连", labelEn: "Dalian", latitude: 38.914, longitude: 121.6147 },
  { id: "shenyang", labelZh: "沈阳", labelEn: "Shenyang", latitude: 41.8057, longitude: 123.4315 },
  { id: "harbin", labelZh: "哈尔滨", labelEn: "Harbin", latitude: 45.8038, longitude: 126.535 },
  { id: "kunming", labelZh: "昆明", labelEn: "Kunming", latitude: 25.0389, longitude: 102.7183 },
  { id: "guiyang", labelZh: "贵阳", labelEn: "Guiyang", latitude: 26.647, longitude: 106.6302 },
  { id: "lhasa", labelZh: "拉萨", labelEn: "Lhasa", latitude: 29.652, longitude: 91.1721 },
  { id: "urumqi", labelZh: "乌鲁木齐", labelEn: "Urumqi", latitude: 43.8256, longitude: 87.6168 },
  { id: "haikou", labelZh: "海口", labelEn: "Haikou", latitude: 20.044, longitude: 110.1999 },
  { id: "sanya", labelZh: "三亚", labelEn: "Sanya", latitude: 18.2528, longitude: 109.5119 },
  { id: "xiamen", labelZh: "厦门", labelEn: "Xiamen", latitude: 24.4798, longitude: 118.0894 },
  { id: "fuzhou", labelZh: "福州", labelEn: "Fuzhou", latitude: 26.0745, longitude: 119.2965 },
  { id: "nanning", labelZh: "南宁", labelEn: "Nanning", latitude: 22.817, longitude: 108.3665 },
  { id: "hongkong", labelZh: "香港", labelEn: "Hong Kong", latitude: 22.3193, longitude: 114.1694 },
  { id: "taipei", labelZh: "台北", labelEn: "Taipei", latitude: 25.033, longitude: 121.5654 },
  { id: "macau", labelZh: "澳门", labelEn: "Macau", latitude: 22.1987, longitude: 113.5439 },
  { id: "tokyo", labelZh: "东京", labelEn: "Tokyo", latitude: 35.6762, longitude: 139.6503 },
  { id: "seoul", labelZh: "首尔", labelEn: "Seoul", latitude: 37.5665, longitude: 126.978 },
  { id: "singapore", labelZh: "新加坡", labelEn: "Singapore", latitude: 1.3521, longitude: 103.8198 },
  { id: "london", labelZh: "伦敦", labelEn: "London", latitude: 51.5074, longitude: -0.1278 },
  { id: "paris", labelZh: "巴黎", labelEn: "Paris", latitude: 48.8566, longitude: 2.3522 },
  { id: "newyork", labelZh: "纽约", labelEn: "New York", latitude: 40.7128, longitude: -74.006 },
  { id: "sanfrancisco", labelZh: "旧金山", labelEn: "San Francisco", latitude: 37.7749, longitude: -122.4194 },
  { id: "sydney", labelZh: "悉尼", labelEn: "Sydney", latitude: -33.8688, longitude: 151.2093 },
  { id: "moscow", labelZh: "莫斯科", labelEn: "Moscow", latitude: 55.7558, longitude: 37.6173 },
  { id: "dubai", labelZh: "迪拜", labelEn: "Dubai", latitude: 25.2048, longitude: 55.2708 },
];

export function findCityPreset(id: string): CityPreset | undefined {
  return WEATHER_CITY_PRESETS.find((preset) => preset.id === id);
}

export function cityPresetLabel(preset: CityPreset, locale: Locale): string {
  return locale === "zh" ? preset.labelZh : preset.labelEn;
}
