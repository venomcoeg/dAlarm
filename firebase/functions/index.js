const { initializeApp, getApps } = require("firebase-admin/app");
const { getMessaging } = require("firebase-admin/messaging");
const logger = require("firebase-functions/logger");
const { onDocumentCreated } = require("firebase-functions/v2/firestore");

if (getApps().length === 0) {
  initializeApp();
}

const VALID_RT_ID = /^rt_[0-9]{2}$/;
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

exports.sendReportAlarmToRt = onDocumentCreated(
  {
    document: "reports/{reportId}",
    region: "us-central1",
    maxInstances: 20,
  },
  async (event) => {
    const snapshot = event.data;
    if (!snapshot) {
      logger.warn("Report create event has no document snapshot.", { reportId: event.params.reportId });
      return;
    }

    const report = snapshot.data();
    const rtId = asString(report.rtId, 20);
    if (!VALID_RT_ID.test(rtId)) {
      logger.error("Refusing to send report with invalid rtId.", {
        reportId: event.params.reportId,
        rtId,
      });
      return;
    }

    // Admin SDK expects the bare topic name (rt_01); FCM addresses it on the wire as /topics/rt_01.
    // All values in a data-only FCM payload must be strings. No `notification` field is added.
    const data = {
      id: asString(event.params.reportId, 128),
      kategori: asString(report.kategori, 40),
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

    // Keep the serialized data payload below FCM's 4 KB data-message limit, including UTF-8 text.
    let detailCharacters = Array.from(data.detailIsi);
    while (Buffer.byteLength(JSON.stringify(data), "utf8") > 3_900 && detailCharacters.length > 0) {
      detailCharacters = detailCharacters.slice(0, Math.floor(detailCharacters.length * 0.9));
      data.detailIsi = detailCharacters.join("");
    }

    try {
      const messageId = await getMessaging().send({
        topic: rtId,
        data,
        android: {
          priority: "high",
        },
      });
      logger.info("Sent high-priority data-only report alarm.", {
        messageId,
        reportId: event.params.reportId,
        topic: rtId,
      });
    } catch (error) {
      logger.error("Failed to send report alarm.", {
        reportId: event.params.reportId,
        topic: rtId,
        error,
      });
      throw error;
    }
  }
);
