import httpClient from "../config/httpClient";
import { API_ENDPOINTS } from "../config/api";
import { transformJob } from "./companyService";

const DEFAULT_PAGE_SIZE = 20;
const MAX_PAGE_SIZE = 50;

const TEXT_FILTER_KEYS = [
  "q",
  "location",
  "category",
  "experienceLevel",
  "workType",
];

const buildSearchParams = (filters) => {
  const safePage =
    Number.isFinite(filters.page) && filters.page >= 0
      ? Math.floor(filters.page)
      : 0;
  const safeSize =
    Number.isFinite(filters.size) && filters.size > 0
      ? Math.min(Math.floor(filters.size), MAX_PAGE_SIZE)
      : DEFAULT_PAGE_SIZE;

  const params = {
    page: safePage,
    size: safeSize,
    sort: filters.sort || "recent",
  };

  for (const key of TEXT_FILTER_KEYS) {
    const trimmed = typeof filters[key] === "string" ? filters[key].trim() : "";
    if (trimmed) {
      params[key] = trimmed;
    }
  }

  if (
    filters.salaryMin !== "" &&
    filters.salaryMin !== null &&
    filters.salaryMin !== undefined
  ) {
    params.salaryMin = filters.salaryMin;
  }
  if (typeof filters.remote === "boolean") {
    params.remote = filters.remote;
  }

  return { params, safePage, safeSize };
};

// Gọi API tìm kiếm và phân trang công khai từ server, hỗ trợ AbortSignal để hủy request cũ.
export const fetchPublicJobs = async (filters = {}, signal) => {
  const { params, safePage, safeSize } = buildSearchParams(filters);
  const response = await httpClient.get(API_ENDPOINTS.JOBS_PUBLIC, {
    params,
    signal,
  });
  const data = response.data || {};

  return {
    content: Array.isArray(data.content) ? data.content.map(transformJob) : [],
    page: data.page ?? safePage,
    size: data.size ?? safeSize,
    totalElements: data.totalElements ?? 0,
    totalPages: data.totalPages ?? 0,
    hasNext: Boolean(data.hasNext),
  };
};

// Tải trực tiếp chi tiết 1 job theo ID cho link /jobs/:id.
export const fetchPublicJobById = async (id, signal) => {
  const response = await httpClient.get(API_ENDPOINTS.JOB_PUBLIC_BY_ID(id), {
    signal,
  });
  return transformJob(response.data);
};
