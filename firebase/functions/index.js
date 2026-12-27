const { initializeApp, getApps } = require("firebase-admin/app");
const { getMessaging } = require("firebase-admin/messaging");
const logger = require("firebase-functions/logger");
const { onDocumentCreated } = require("firebase-functions/v2/firestore");

if (getApps().length === 0) {
  initializeApp();
}

const VALID_RT_ID = /^rt_[0-9]{2}$/;
const VALID_GROUP_ID = /^[A-Z0-9]{8,10}$/;
const MAX_FIELD_LENGTH = 2_000;

function asString(value, maxLength = MAX_FIELD_LENGTH) {
  if (value === undefined || value === null) return "";
  return String(value).slice(0, maxLength);
}

function coordinateString(value) {
  if (typeof value === "number" && Number.isFinite(value)) {
    return String(value);
  }
  return "";
}

function timestampString(value, fallback) {
  if (typeof value === "number" && Number.isFinite(value)) {
    return String(Math.trunc(value));
  }
  if (value && typeof value.toMillis === "function") {
    return String(value.toMillis());
  }
  return String(fallback);
}

function trimPayloadToLimit(data, key) {
  let chars = Array.from(data[key]);
  while (Buffer.byteLength(JSON.stringify(data), "utf8") > 3_900 && chars.length > 0) {
    chars = chars.slice(0, Math.floor(chars.length * 0.9));
    data[key] = chars.join("");
  }
}

exports.sendWargaBaruToGroup = onDocumentCreated(
  {
    document: "groups/{groupId}/warga_baru/{crosscheckId}",
    region: "us-central1",
    maxInstances: 20,
  },
  async (event) => {
    const snapshot = event.data;
    const groupId = asString(event.params.groupId, 20);
    if (!snapshot) {
      logger.warn("Warga baru create event has no document snapshot.", {
        crosscheckId: event.params.crosscheckId,
        groupId,
      });
      return;
    }
    if (!VALID_GROUP_ID.test(groupId)) {
      logger.error("Refusing warga baru with invalid Group ID.", { groupId });
      return;
    }

    const warga = snapshot.data();
    if (warga.groupId && asString(warga.groupId, 20) !== groupId) {
      logger.error("Warga baru groupId mismatch.", { groupId, dataGroupId: warga.groupId });
      return;
    }
    const rtId = asString(warga.rtId, 20);
    if (!VALID_RT_ID.test(rtId)) {
      logger.error("Refusing warga baru with invalid rtId.", { groupId, rtId });
      return;
    }

    // Only non-sensitive display fields are forwarded. NIK/WA are never part of this payload.
    const data = {
      type: "warga_baru",
      id: asString(event.params.crosscheckId, 128),
      groupId,
      nama: asString(warga.nama, 100),
      alamat: asString(warga.alamat, 220),
      wilayah: asString(warga.wilayah, 120),
      kode: asString(warga.kode, 60),
      rtId,
      createdAt: timestampString(warga.createdAt, snapshot.createTime.toMillis()),
    };

    try {
      const messageId = await getMessaging().send({
        topic: groupId,
        data,
        android: { priority: "high" },
      });
      logger.info("Sent data-only warga baru crosscheck.", {
        messageId,
        crosscheckId: event.params.crosscheckId,
        topic: groupId,
      });
    } catch (error) {
      logger.error("Failed to send warga baru crosscheck.", {
        crosscheckId: event.params.crosscheckId,
        topic: groupId,
        error,
      });
      throw error;
    }
  }
);

exports.sendReportAlarmToGroup = onDocumentCreated(
  {
    document: "groups/{groupId}/alarms/{reportId}",
    region: "us-central1",
    maxInstances: 20,
  },
  async (event) => {
    const snapshot = event.data;
    const groupId = asString(event.params.groupId, 20);
    if (!snapshot) {
      logger.warn("Alarm create event has no document snapshot.", {
        reportId: event.params.reportId,
        groupId,
      });
      return;
    }
    if (!VALID_GROUP_ID.test(groupId)) {
      logger.error("Refusing alarm with invalid Group ID.", { groupId });
      return;
    }

    const report = snapshot.data();
    if (report.groupId && asString(report.groupId, 20) !== groupId) {
      logger.error("Alarm groupId mismatch.", { groupId, dataGroupId: report.groupId });
      return;
    }
    const rtId = asString(report.rtId, 20);
    if (!VALID_RT_ID.test(rtId)) {
      logger.error("Refusing alarm with invalid rtId.", { groupId, rtId });
      return;
    }

    // Data-only high-priority payload. Kategori terpadu DARURAT + nama kriteria.
    const data = {
      id: asString(event.params.reportId, 128),
      groupId,
      kategori: "darurat",
      criterion: asString(report.criterion, 80),
      pelaporUid: asString(report.pelaporUid, 128),
      pelaporNama: asString(report.pelaporNama, 100),
      nomorRumahBlok: asString(report.nomorRumahBlok, 40),
      rtId,
      waktuKejadian: asString(report.waktuKejadian, 50),
      judulRingkas: asString(report.judulRingkas, 120),
      detailIsi: asString(report.detailIsi, MAX_FIELD_LENGTH),
      latitude: coordinateString(report.latitude),
      longitude: coordinateString(report.longitude),
      timestamp: timestampString(report.timestamp, snapshot.createTime.toMillis()),
    };
    trimPayloadToLimit(data, "detailIsi");

    try {
      const messageId = await getMessaging().send({
        topic: groupId,
        data,
        android: { priority: "high" },
      });
      logger.info("Sent high-priority data-only report alarm.", {
        messageId,
        reportId: event.params.reportId,
        topic: groupId,
      });
    } catch (error) {
      logger.error("Failed to send report alarm.", {
        reportId: event.params.reportId,
        topic: groupId,
        error,
      });
      throw error;
    }
  }
);

exports.sendInfoToGroup = onDocumentCreated(
  {
    document: "groups/{groupId}/info/{infoId}",
    region: "us-central1",
    maxInstances: 20,
  },
  async (event) => {
    const snapshot = event.data;
    const groupId = asString(event.params.groupId, 20);
    if (!snapshot) {
      logger.warn("Info create event has no document snapshot.", {
        infoId: event.params.infoId,
        groupId,
      });
      return;
    }
    if (!VALID_GROUP_ID.test(groupId)) {
      logger.error("Refusing info with invalid Group ID.", { groupId });
      return;
    }

    const info = snapshot.data();
    if (info.groupId && asString(info.groupId, 20) !== groupId) {
      logger.error("Info groupId mismatch.", { groupId, dataGroupId: info.groupId });
      return;
    }

    const data = {
      type: "info",
      infoId: asString(event.params.infoId, 128),
      id: asString(event.params.infoId, 128),
      groupId,
      jenis: asString(info.jenis, 60),
      judul: asString(info.judul, 120),
      isi: asString(info.isi, MAX_FIELD_LENGTH),
      pengirimUid: asString(info.pengirimUid, 128),
      pengirimNama: asString(info.pengirimNama, 100),
      nomorRumahBlok: asString(info.nomorRumahBlok, 40),
      rtId: asString(info.rtId, 20),
      waktuKirim: timestampString(info.waktuKirim, snapshot.createTime.toMillis()),
      timestamp: timestampString(info.waktuKirim, snapshot.createTime.toMillis()),
    };
    trimPayloadToLimit(data, "isi");

    try {
      const messageId = await getMessaging().send({
        topic: groupId,
        data,
        android: { priority: "high" },
      });
      logger.info("Sent data-only Info Lingkungan notification.", {
        messageId,
        infoId: event.params.infoId,
        topic: groupId,
      });
    } catch (error) {
      logger.error("Failed to send Info Lingkungan notification.", {
        infoId: event.params.infoId,
        topic: groupId,
        error,
      });
      throw error;
    }
  }
);
