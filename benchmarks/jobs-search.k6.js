import http from 'k6/http';
import { check } from 'k6';
import { Trend } from 'k6/metrics';

// Chọn chế độ đo: "old" (endpoint cũ trả toàn bộ 30 công ty + 1.000 job) hoặc "new" (phân trang phía server).
const MODE = (__ENV.MODE || 'new').toLowerCase();
if (MODE !== 'old' && MODE !== 'new') {
  throw new Error(`Invalid MODE="${MODE}". Expected "old" or "new".`);
}

const BASE_URL = (__ENV.BASE_URL || 'http://localhost:8082').replace(/\/+$/, '');
const VUS = Number(__ENV.VUS || 20);
const DURATION = __ENV.DURATION || '30s';

const ENDPOINTS = {
  old: '/api/v1/companies/public',
  new: '/api/v1/jobs/public?page=0&size=20&category=Technology&sort=recent',
};

const TARGET_URL = `${BASE_URL}${ENDPOINTS[MODE]}`;

// Metric riêng để đo đúng kích thước payload (byte) kể cả khi server trả Transfer-Encoding: chunked.
const responsePayloadBytes = new Trend('response_payload_bytes', false);

export const options = {
  vus: VUS,
  duration: DURATION,
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
  thresholds: {
    http_req_failed: ['rate<0.01'],
    checks: ['rate>0.99'],
  },
};

// Kiểm tra contract dữ liệu đúng 1 lần trước khi chạy tải (không tốn RAM parse JSON trong vòng lặp).
export function setup() {
  const res = http.get(TARGET_URL, { tags: { mode: MODE, phase: 'setup' } });
  if (res.status !== 200) {
    throw new Error(`Setup failed for MODE=${MODE} at ${TARGET_URL}: HTTP ${res.status}`);
  }

  const data = JSON.parse(res.body);
  if (MODE === 'old') {
    if (!Array.isArray(data) || data.length === 0) {
      throw new Error(`MODE=old expected non-empty company array, got ${typeof data}`);
    }
    const totalJobs = data.reduce(
      (sum, company) => sum + (Array.isArray(company.jobs) ? company.jobs.length : 0),
      0
    );
    if (totalJobs === 0) {
      throw new Error('MODE=old expected nested jobs count > 0');
    }
    return { mode: MODE, url: TARGET_URL, companies: data.length, totalJobs };
  }

  if (
    !data ||
    !Array.isArray(data.content) ||
    data.content.length !== 20 ||
    data.page !== 0 ||
    data.size !== 20 ||
    !(data.totalElements > 0)
  ) {
    throw new Error(`MODE=new contract mismatch: ${res.body.slice(0, 300)}`);
  }
  return { mode: MODE, url: TARGET_URL, pageSize: data.content.length, totalElements: data.totalElements };
}

export default function () {
  // Dùng responseType binary để tránh cấp phát chuỗi UTF-8 ~1MB trong JS runtime của k6 và lấy byteLength chính xác.
  const res = http.get(TARGET_URL, {
    responseType: 'binary',
    tags: { mode: MODE },
  });

  const bodyBytes = res.body ? res.body.byteLength : 0;
  responsePayloadBytes.add(bodyBytes);

  check(res, {
    'status is 200': (r) => r.status === 200,
    'content-type is json': (r) => {
      const ct = r.headers['Content-Type'] || r.headers['content-type'] || '';
      return ct.toLowerCase().includes('application/json');
    },
    'response body non-empty': () => bodyBytes > 0,
  });
}
