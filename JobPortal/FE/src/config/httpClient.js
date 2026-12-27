import axios from "axios";
import { API_BASE_URL, API_TIMEOUT } from "./api";

const COLD_START_DELAY_MS = 3000;
const pendingTimers = new Map();
const slowTokens = new Set();
const coldStartListeners = new Set();
let coldStartVisible = false;

const syncColdStartState = () => {
  const next = slowTokens.size > 0;
  if (next === coldStartVisible) {
    return;
  }
  coldStartVisible = next;
  coldStartListeners.forEach((listener) => listener());
};

const trackRequestStart = (config) => {
  if (!config) {
    return;
  }
  const token = Symbol("cold-start");
  config._coldStartToken = token;
  const timerId = setTimeout(() => {
    pendingTimers.delete(token);
    slowTokens.add(token);
    syncColdStartState();
  }, COLD_START_DELAY_MS);
  pendingTimers.set(token, timerId);
};

const trackRequestEnd = (config) => {
  const token = config?._coldStartToken;
  if (!token) {
    return;
  }
  delete config._coldStartToken;
  const timerId = pendingTimers.get(token);
  if (timerId !== undefined) {
    clearTimeout(timerId);
    pendingTimers.delete(token);
  }
  slowTokens.delete(token);
  syncColdStartState();
};

export const subscribeColdStart = (listener) => {
  coldStartListeners.add(listener);
  return () => coldStartListeners.delete(listener);
};

export const getColdStartState = () => coldStartVisible;

/**
 * Create axios instance with default configuration
 */
// Dùng Bearer JWT thuần trong header, bỏ withCredentials và pre-flight CSRF để tránh lỗi cookie cross-domain.
const httpClient = axios.create({
  baseURL: API_BASE_URL,
  timeout: API_TIMEOUT,
  headers: {
    "Content-Type": "application/json",
  },
});

/**
 * Public endpoints that don't require authentication
 * These endpoints will not include the Authorization header
 */
const PUBLIC_ENDPOINTS = [
  "/auth/login/public",
  "/auth/register/public",
  "/companies/public",
  "/contacts/public",
  "/jobs/public",
  "/system/status/public",
];

// Pattern cho route công khai có path variable như /jobs/{id}/public để không gửi token cũ/hết hạn.
const PUBLIC_ENDPOINT_PATTERNS = [/^\/jobs\/[^/]+\/public(\?.*)?$/];

/**
 * Check if the request URL is a public endpoint
 */
// Tránh gắn token cũ/hỏng lên các API công khai.
const isPublicEndpoint = (url) => {
  if (!url) {
    return false;
  }
  const matchesStatic = PUBLIC_ENDPOINTS.some((endpoint) => {
    return (
      url === endpoint ||
      url.startsWith(endpoint + "/") ||
      url.startsWith(endpoint + "?")
    );
  });
  return (
    matchesStatic ||
    PUBLIC_ENDPOINT_PATTERNS.some((pattern) => pattern.test(url))
  );
};

/**
 * Request Interceptor
 * Automatically adds Bearer token for non-public endpoints
 */
httpClient.interceptors.request.use(
  (config) => {
    // Tự động gắn Bearer token từ localStorage cho các request cần xác thực.
    if (!isPublicEndpoint(config.url)) {
      const token = localStorage.getItem("authToken");
      if (token) {
        config.headers["Authorization"] = `Bearer ${token}`;
      }
    }

    trackRequestStart(config);
    return config;
  },
  (error) => {
    trackRequestEnd(error?.config);
    console.error("[HTTP Request Error]", error);
    return Promise.reject(error);
  }
);

/**
 * Response Interceptor
 * Handles response transformations and error handling
 */
httpClient.interceptors.response.use(
  (response) => {
    trackRequestEnd(response?.config);
    return response;
  },
  (error) => {
    trackRequestEnd(error?.config);
    // Bỏ qua log lỗi cho các request bị hủy chủ động bằng AbortController (debounce / đổi trang / unmount).
    if (axios.isCancel(error)) {
      return Promise.reject(error);
    }

    if (error.response) {
      console.error("[HTTP Response Error]", {
        status: error.response.status,
        data: error.response.data,
        url: error.config.url,
      });

      switch (error.response.status) {
        // 401: xóa session local và chuyển về trang đăng nhập (trừ khi đang ở /login hoặc gọi API login).
        case 401: {
          const isLoginRequest = error.config.url.includes("/auth/login");
          const isOnLoginPage = window.location.pathname === "/login";

          if (!isLoginRequest && !isOnLoginPage) {
            localStorage.removeItem("authToken");
            localStorage.removeItem("jobPortalUser");
            window.location.href = "/login";
          } else {
            localStorage.removeItem("authToken");
            localStorage.removeItem("jobPortalUser");
          }

          break;
        }
        case 403:
          console.error("Access forbidden");
          break;
        case 404:
          console.error("Resource not found");
          break;
        case 500:
          console.error("Internal server error");
          break;
        default:
          console.error("An error occurred");
      }
    } else if (error.request) {
      console.error("[HTTP No Response]", error.request);
    } else {
      console.error("[HTTP Error]", error.message);
    }

    return Promise.reject(error);
  }
);

export default httpClient;
