import { expect, test } from "vitest";
import {
  BACKEND_COMPATIBILITY,
  COMPATIBILITY_DEVICES,
  COMPATIBILITY_STATUS_META,
  KNOWN_LIMITATIONS,
  ROM_BACKGROUND_GUIDES,
  pickText,
  statusMeta,
  type CompatibilityStatus,
} from "../../../src/data/compatibility.ts";

const EXPECTED_STATUSES: CompatibilityStatus[] = [
  "verified",
  "partial",
  "theoretical",
  "known-limitation",
  "unsupported",
];

test("兼容性分级枚举固定包含五级且中英文说明非空", () => {
  expect(COMPATIBILITY_STATUS_META.map((item) => item.id)).toEqual(EXPECTED_STATUSES);
  for (const meta of COMPATIBILITY_STATUS_META) {
    expect(meta.label.zh.trim().length).toBeGreaterThan(0);
    expect(meta.label.en.trim().length).toBeGreaterThan(0);
    expect(meta.description.zh.trim().length).toBeGreaterThan(0);
    expect(meta.description.en.trim().length).toBeGreaterThan(0);
    expect(statusMeta(meta.id)).toBe(meta);
  }
});

test("设备兼容表包含 Xiaomi 12 Pro 真机实证记录且不把未测 ROM 标为已验证", () => {
  const verified = COMPATIBILITY_DEVICES.filter((d) => d.status === "verified");
  expect(verified.length).toBe(1);
  expect(verified[0].deviceModel).toContain("Xiaomi 12 Pro");
  expect(verified[0].rom).toContain("HyperOS 2");
  expect(verified[0].androidVersion).toContain("Android 14");
  expect(verified[0].gazeKeepVersion).toBe("v1.1.8");
  expect(verified[0].testedAt).toMatch(/^\d{4}-\d{2}-\d{2}$/);

  const unverifiedRoms = COMPATIBILITY_DEVICES.filter((d) =>
    /ColorOS|OriginOS|One UI|HarmonyOS|armeabi-v7a/i.test(`${d.deviceModel} ${d.rom}`),
  );
  expect(unverifiedRoms.length).toBeGreaterThanOrEqual(4);
  for (const device of unverifiedRoms) {
    expect(device.status).toBe("theoretical");
  }

  for (const device of COMPATIBILITY_DEVICES) {
    expect(device.deviceModel.trim().length).toBeGreaterThan(0);
    expect(device.rom.trim().length).toBeGreaterThan(0);
    expect(device.androidVersion.trim().length).toBeGreaterThan(0);
    expect(device.gazeKeepVersion.trim().length).toBeGreaterThan(0);
    expect(device.backend.trim().length).toBeGreaterThan(0);
    expect(device.testedAt.trim().length).toBeGreaterThan(0);
    expect(pickText(device.summary, "zh").trim().length).toBeGreaterThan(0);
    expect(pickText(device.summary, "en").trim().length).toBeGreaterThan(0);
    if (device.status === "verified" || device.status === "partial") {
      expect(device.testedAt).toMatch(/^\d{4}-\d{2}-\d{2}$/);
      expect(device.gazeKeepVersion).toMatch(/^v\d+\.\d+\.\d+/);
    }
  }
});

test("三后端说明、分 ROM 后台策略与已知限制完整覆盖且无空文案", () => {
  expect(BACKEND_COMPATIBILITY.map((b) => b.id)).toEqual(["lsposed", "shizuku", "accessibility"]);
  expect(ROM_BACKGROUND_GUIDES.length).toBeGreaterThanOrEqual(5);
  expect(KNOWN_LIMITATIONS.some((item) => item.status === "known-limitation")).toBe(true);
  expect(KNOWN_LIMITATIONS.some((item) => item.status === "unsupported")).toBe(true);

  for (const item of [...BACKEND_COMPATIBILITY, ...ROM_BACKGROUND_GUIDES, ...KNOWN_LIMITATIONS]) {
    for (const value of Object.values(item)) {
      if (value && typeof value === "object" && "zh" in value && "en" in value) {
        expect(value.zh.trim().length).toBeGreaterThan(0);
        expect(value.en.trim().length).toBeGreaterThan(0);
      }
    }
  }
});
