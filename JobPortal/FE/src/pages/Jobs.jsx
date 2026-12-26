import { useState, useEffect, useCallback, useRef } from "react";
import { Link, useSearchParams, useNavigate } from "react-router-dom";
import { jobTitles, experienceLevels } from "../data/mockData";
import { useJobs } from "../context/JobContext";
import { useAuth } from "../context/AuthContext";
import { fetchPublicJobs } from "../services/jobService";
import ApplyJobModal from "../components/ApplyJobModal";
import ConfirmationModal from "../components/ConfirmationModal";

const JOBS_PER_PAGE = 20;
const DEBOUNCE_MS = 350;
const VALID_SORTS = ["recent", "salary-high", "salary-low", "company"];

const Jobs = () => {
  const [searchParams, setSearchParams] = useSearchParams();
  const navigate = useNavigate();

  // Dùng URL query params làm nguồn sự thật duy nhất để copy/refresh URL giữ nguyên bộ lọc và trang.
  // Hỗ trợ thêm param cũ (?search= từ Hero, ?company= từ CompanyDetail) để không làm gãy link nội bộ.
  const urlQ =
    searchParams.get("q") ||
    searchParams.get("search") ||
    searchParams.get("company") ||
    "";
  const urlLocation = searchParams.get("location") || "";
  const categoryFilter = searchParams.get("category") || "";
  const experienceFilter = searchParams.get("experienceLevel") || "";
  const workTypeFilter = searchParams.get("workType") || "";
  const salaryMinFilter = searchParams.get("salaryMin") || "";
  const remoteOnly = searchParams.get("remote") === "true";
  const rawSort = searchParams.get("sort") || "recent";
  const sortBy = VALID_SORTS.includes(rawSort) ? rawSort : "recent";
  const parsedPage = parseInt(searchParams.get("page") || "1", 10);
  const currentPage = Number.isFinite(parsedPage) && parsedPage >= 1 ? parsedPage : 1;

  // State cục bộ chỉ giữ giá trị đang gõ cho 3 ô nhập cần debounce.
  const [searchInput, setSearchInput] = useState(urlQ);
  const [locationInput, setLocationInput] = useState(urlLocation);
  const [salaryMinInput, setSalaryMinInput] = useState(salaryMinFilter);
  const lastCommittedRef = useRef({
    q: urlQ,
    location: urlLocation,
    salaryMin: salaryMinFilter,
  });

  const [jobs, setJobs] = useState([]);
  const [totalElements, setTotalElements] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [refreshTick, setRefreshTick] = useState(0);

  const [notification, setNotification] = useState(null);
  const [showApplyModal, setShowApplyModal] = useState(false);
  const [showWithdrawModal, setShowWithdrawModal] = useState(false);
  const [selectedJob, setSelectedJob] = useState(null);

  const {
    applyForJob,
    saveJob,
    unsaveJob,
    isJobApplied,
    isJobSaved,
    withdrawApplication,
  } = useJobs();
  const { isAuthenticated, isJobSeeker, isEmployer, user } = useAuth();

  const updateUrlParams = useCallback(
    (updates, { resetPage = false, replace = false } = {}) => {
      // Đọc trực tiếp window.location.search thay vì searchParams trong closure render để khi đổi nhiều filter
      // cùng lúc (hoặc ngay trước khi debounce chạy), các cập nhật không ghi đè mất tham số của nhau.
      const next = new URLSearchParams(window.location.search);
      const currentQ =
        next.get("q") || next.get("search") || next.get("company") || "";

      // Chuẩn hóa ?search= và ?company= sang ?q= nhưng vẫn giữ giá trị cũ nếu lần cập nhật này không đổi q.
      if (!("q" in updates) && (next.has("search") || next.has("company"))) {
        if (currentQ) next.set("q", currentQ);
      }
      next.delete("search");
      next.delete("company");

      Object.entries(updates).forEach(([key, value]) => {
        if (
          value === "" ||
          value === null ||
          value === undefined ||
          value === false ||
          (key === "sort" && value === "recent") ||
          (key === "page" && Number(value) <= 1)
        ) {
          next.delete(key);
        } else {
          next.set(key, String(value));
        }
      });

      if (resetPage) {
        next.delete("page");
      }

      setSearchParams(next, { replace });
    },
    [setSearchParams]
  );

  // Đồng bộ ngược từ URL vào ô nhập khi URL đổi từ bên ngoài (Back/Forward, link Hero/CompanyDetail).
  // So với lastCommittedRef để không ghi đè chữ người dùng đang gõ trong lúc debounce vừa commit.
  useEffect(() => {
    if (urlQ !== lastCommittedRef.current.q) {
      lastCommittedRef.current.q = urlQ;
      setSearchInput(urlQ);
    }
    if (urlLocation !== lastCommittedRef.current.location) {
      lastCommittedRef.current.location = urlLocation;
      setLocationInput(urlLocation);
    }
    if (salaryMinFilter !== lastCommittedRef.current.salaryMin) {
      lastCommittedRef.current.salaryMin = salaryMinFilter;
      setSalaryMinInput(salaryMinFilter);
    }
  }, [urlQ, urlLocation, salaryMinFilter]);

  // Debounce 350ms cho 3 ô nhập text/số để tránh bắn request liên tục mỗi lần gõ phím.
  useEffect(() => {
    const nextQ = searchInput.trim();
    const nextLocation = locationInput.trim();
    const nextSalaryMin = salaryMinInput.trim();

    if (
      nextQ === urlQ &&
      nextLocation === urlLocation &&
      nextSalaryMin === salaryMinFilter
    ) {
      return undefined;
    }

    const timer = setTimeout(() => {
      lastCommittedRef.current = {
        q: nextQ,
        location: nextLocation,
        salaryMin: nextSalaryMin,
      };
      updateUrlParams(
        {
          q: nextQ,
          location: nextLocation,
          salaryMin: nextSalaryMin,
        },
        { resetPage: true, replace: true }
      );
    }, DEBOUNCE_MS);

    return () => clearTimeout(timer);
  }, [
    searchInput,
    locationInput,
    salaryMinInput,
    urlQ,
    urlLocation,
    salaryMinFilter,
    updateUrlParams,
  ]);

  // Tải danh sách job từ API phân trang server-side mỗi khi URL params thay đổi; hủy request cũ nếu đổi nhanh.
  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError(null);

    fetchPublicJobs(
      {
        q: urlQ,
        location: urlLocation,
        category: categoryFilter,
        experienceLevel: experienceFilter,
        workType: workTypeFilter,
        salaryMin: salaryMinFilter,
        remote: remoteOnly ? true : undefined,
        sort: sortBy,
        page: currentPage - 1,
        size: JOBS_PER_PAGE,
      },
      controller.signal
    )
      .then((data) => {
        setJobs(data.content);
        setTotalElements(data.totalElements);
        setTotalPages(data.totalPages);
      })
      .catch((err) => {
        if (err.name === "CanceledError" || err.code === "ERR_CANCELED") {
          return;
        }
        setError(
          err.response?.data?.message ||
            "Failed to load jobs. Please try again later."
        );
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setLoading(false);
        }
      });

    return () => controller.abort();
  }, [
    urlQ,
    urlLocation,
    categoryFilter,
    experienceFilter,
    workTypeFilter,
    salaryMinFilter,
    remoteOnly,
    sortBy,
    currentPage,
    refreshTick,
  ]);

  const resetFilters = () => {
    lastCommittedRef.current = { q: "", location: "", salaryMin: "" };
    setSearchInput("");
    setLocationInput("");
    setSalaryMinInput("");
    setSearchParams({}, { replace: true });
  };

  const handlePageChange = (nextPage) => {
    const clamped = Math.max(1, Math.min(nextPage, totalPages || 1));
    updateUrlParams({ page: clamped });
    window.scrollTo({ top: 0, behavior: "smooth" });
  };

  const updateLocalApplicationsCount = (jobId, delta) => {
    setJobs((prevJobs) =>
      prevJobs.map((job) =>
        job.id === jobId
          ? {
              ...job,
              applicationsCount: Math.max((job.applicationsCount || 0) + delta, 0),
            }
          : job
      )
    );
  };

  const showNotification = (message, type = "success") => {
    setNotification({ message, type });
    setTimeout(() => setNotification(null), 3000);
  };

  const handleQuickApply = (job) => {
    if (!isAuthenticated || !isJobSeeker) return;
    setSelectedJob(job);
    setShowApplyModal(true);
  };

  const confirmApply = async (coverLetter) => {
    if (!selectedJob) return;

    const result = await applyForJob(selectedJob, coverLetter);
    if (result.success) {
      updateLocalApplicationsCount(selectedJob.id, 1);
      showNotification(result.message, "success");
    } else {
      if (result.requiresProfile) {
        showNotification(result.error, "error");
        setTimeout(() => {
          navigate("/profile");
        }, 2000);
      } else {
        showNotification(result.error, "error");
      }
    }
    setSelectedJob(null);
  };

  const handleWithdraw = (job) => {
    setSelectedJob(job);
    setShowWithdrawModal(true);
  };

  const confirmWithdraw = async () => {
    if (!selectedJob) return;

    const result = await withdrawApplication(selectedJob.id);
    if (result.success) {
      updateLocalApplicationsCount(selectedJob.id, -1);
      showNotification(result.message, "success");
    } else {
      showNotification(result.error, "error");
    }
    setSelectedJob(null);
  };

  const handleSaveToggle = async (job) => {
    if (!isAuthenticated || !isJobSeeker) return;

    const isSaved = isJobSaved(job.id);
    const result = isSaved ? await unsaveJob(job.id) : await saveJob(job);

    if (result.success) {
      showNotification(result.message, "success");
    } else {
      showNotification(result.error, "error");
    }
  };

  const formatSalary = (min, max) => {
    return `$${(min / 1000).toFixed(0)}k - $${(max / 1000).toFixed(0)}k`;
  };

  const getTimeAgo = (dateString) => {
    const date = new Date(dateString);
    const now = new Date();
    const diffInHours = Math.floor((now - date) / (1000 * 60 * 60));

    if (diffInHours < 24) {
      return `${diffInHours}h ago`;
    } else {
      const diffInDays = Math.floor(diffInHours / 24);
      return `${diffInDays}d ago`;
    }
  };

  const rangeStart = jobs.length > 0 ? (currentPage - 1) * JOBS_PER_PAGE + 1 : 0;
  const rangeEnd =
    jobs.length > 0 ? Math.min(rangeStart + jobs.length - 1, totalElements) : 0;
  const paginationStart = Math.max(1, Math.min(currentPage - 2, totalPages - 4));
  const paginationEnd = Math.min(totalPages, paginationStart + 4);
  const pageNumbers = [];
  for (let p = paginationStart; p <= paginationEnd; p += 1) {
    pageNumbers.push(p);
  }

  return (
    <div className="min-h-screen bg-gradient-to-br from-gray-50 via-white to-gray-100 dark:from-gray-950 dark:via-gray-900 dark:to-gray-800 pt-20">
      {/* Header */}
      <div className="relative bg-gradient-to-br from-primary-50 via-purple-50 to-blue-50 dark:from-gray-900 dark:via-purple-950/20 dark:to-blue-950/20 py-16">
        <div className="absolute inset-0 overflow-hidden">
          <div className="absolute -top-40 -right-40 w-80 h-80 bg-gradient-to-br from-primary-400 to-purple-600 rounded-full opacity-10 blur-3xl"></div>
          <div className="absolute -bottom-40 -left-40 w-96 h-96 bg-gradient-to-tr from-blue-400 to-purple-600 rounded-full opacity-10 blur-3xl"></div>
        </div>

        <div className="relative z-10 max-w-7xl mx-auto px-4 sm:px-6 lg:px-8">
          <div className="text-center mb-12">
            <h1 className="text-4xl md:text-6xl font-black text-gray-900 dark:text-white mb-6">
              <span className="bg-gradient-to-r from-gray-900 via-primary-600 to-purple-600 dark:from-white dark:via-primary-400 dark:to-purple-400 bg-clip-text text-transparent">
                Find Your Perfect Job
              </span>
            </h1>
            <p className="text-xl text-gray-600 dark:text-gray-300 max-w-3xl mx-auto mb-6">
              Explore {totalElements} job opportunities from top companies
              worldwide
            </p>
            <div className="flex justify-center">
              <button
                onClick={() => setRefreshTick((prev) => prev + 1)}
                disabled={loading}
                className="inline-flex items-center gap-2 px-4 py-2 rounded-lg font-medium transition-colors bg-primary-600 hover:bg-primary-700 text-white disabled:opacity-60 disabled:cursor-not-allowed"
              >
                <svg
                  className={`w-5 h-5 ${loading ? "animate-spin" : ""}`}
                  fill="none"
                  stroke="currentColor"
                  viewBox="0 0 24 24"
                >
                  <path
                    strokeLinecap="round"
                    strokeLinejoin="round"
                    strokeWidth={2}
                    d="M4 4v5h.582m15.356 2A8.001 8.001 0 004.582 9m0 0H9m11 11v-5h-.581m0 0a8.003 8.003 0 01-15.357-2m15.357 2H15"
                  />
                </svg>
                <span>{loading ? "Refreshing..." : "Refresh"}</span>
              </button>
            </div>
          </div>

          {/* Search and Filters */}
          <div className="max-w-6xl mx-auto">
            <div className="bg-white dark:bg-gray-800 backdrop-blur-xl rounded-3xl shadow-2xl border-2 border-gray-200 dark:border-gray-700 p-8 mb-8">
              {/* Main Search */}
              <div className="flex flex-col lg:flex-row gap-4 mb-6">
                <div className="flex-1">
                  <div className="relative">
                    <svg
                      className="absolute left-4 top-4 h-6 w-6 text-gray-400"
                      fill="none"
                      stroke="currentColor"
                      viewBox="0 0 24 24"
                    >
                      <path
                        strokeLinecap="round"
                        strokeLinejoin="round"
                        strokeWidth={2}
                        d="M21 21l-6-6m2-5a7 7 0 11-14 0 7 7 0 0114 0z"
                      />
                    </svg>
                    <input
                      type="text"
                      placeholder="Job title, company, or keywords..."
                      className="w-full pl-12 pr-4 py-4 border border-gray-200 dark:border-gray-600 rounded-2xl focus:ring-4 focus:ring-primary-500/20 focus:border-primary-500 bg-white dark:bg-gray-700 text-gray-900 dark:text-white placeholder-gray-500 dark:placeholder-gray-400 text-lg"
                      value={searchInput}
                      onChange={(e) => setSearchInput(e.target.value)}
                    />
                  </div>
                </div>
                <div className="flex-1">
                  <div className="relative">
                    <svg
                      className="absolute left-4 top-4 h-6 w-6 text-gray-400"
                      fill="none"
                      stroke="currentColor"
                      viewBox="0 0 24 24"
                    >
                      <path
                        strokeLinecap="round"
                        strokeLinejoin="round"
                        strokeWidth={2}
                        d="M17.657 16.657L13.414 20.9a1.998 1.998 0 01-2.827 0l-4.244-4.243a8 8 0 1111.314 0z"
                      />
                      <path
                        strokeLinecap="round"
                        strokeLinejoin="round"
                        strokeWidth={2}
                        d="M15 11a3 3 0 11-6 0 3 3 0 016 0z"
                      />
                    </svg>
                    <input
                      type="text"
                      placeholder="City, state, or country..."
                      className="w-full pl-12 pr-4 py-4 border border-gray-200 dark:border-gray-600 rounded-2xl focus:ring-4 focus:ring-primary-500/20 focus:border-primary-500 bg-white dark:bg-gray-700 text-gray-900 dark:text-white placeholder-gray-500 dark:placeholder-gray-400 text-lg"
                      value={locationInput}
                      onChange={(e) => setLocationInput(e.target.value)}
                    />
                  </div>
                </div>
              </div>

              {/* Advanced Filters */}
              <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-4 gap-4 mb-6">
                <select
                  className="px-4 py-3 border border-gray-200 dark:border-gray-600 rounded-xl bg-white dark:bg-gray-700 text-gray-900 dark:text-white focus:ring-4 focus:ring-primary-500/20 focus:border-primary-500"
                  value={categoryFilter}
                  onChange={(e) =>
                    updateUrlParams({ category: e.target.value }, { resetPage: true })
                  }
                >
                  <option value="">All Categories</option>
                  {Object.keys(jobTitles).map((category) => (
                    <option key={category} value={category}>
                      {category}
                    </option>
                  ))}
                </select>

                <select
                  className="px-4 py-3 border border-gray-200 dark:border-gray-600 rounded-xl bg-white dark:bg-gray-700 text-gray-900 dark:text-white focus:ring-4 focus:ring-primary-500/20 focus:border-primary-500"
                  value={experienceFilter}
                  onChange={(e) =>
                    updateUrlParams(
                      { experienceLevel: e.target.value },
                      { resetPage: true }
                    )
                  }
                >
                  <option value="">All Experience</option>
                  {experienceLevels.map((level) => (
                    <option key={level} value={level}>
                      {level}
                    </option>
                  ))}
                </select>

                <select
                  className="px-4 py-3 border border-gray-200 dark:border-gray-600 rounded-xl bg-white dark:bg-gray-700 text-gray-900 dark:text-white focus:ring-4 focus:ring-primary-500/20 focus:border-primary-500"
                  value={workTypeFilter}
                  onChange={(e) =>
                    updateUrlParams({ workType: e.target.value }, { resetPage: true })
                  }
                >
                  <option value="">All Work Types</option>
                  <option value="Remote">Remote</option>
                  <option value="Hybrid">Hybrid</option>
                  <option value="On-site">On-site</option>
                </select>

                <input
                  type="number"
                  min="0"
                  placeholder="Min Salary ($)"
                  className="px-4 py-3 border border-gray-200 dark:border-gray-600 rounded-xl bg-white dark:bg-gray-700 text-gray-900 dark:text-white focus:ring-4 focus:ring-primary-500/20 focus:border-primary-500 placeholder-gray-500 dark:placeholder-gray-400"
                  value={salaryMinInput}
                  onChange={(e) => setSalaryMinInput(e.target.value)}
                />
              </div>

              {/* Remote Toggle and Actions */}
              <div className="flex flex-col sm:flex-row justify-between items-center gap-4">
                <div className="flex items-center space-x-4">
                  <label className="flex items-center cursor-pointer">
                    <input
                      type="checkbox"
                      className="sr-only"
                      checked={remoteOnly}
                      onChange={(e) =>
                        updateUrlParams(
                          { remote: e.target.checked },
                          { resetPage: true }
                        )
                      }
                    />
                    <div
                      className={`relative w-12 h-6 rounded-full transition-colors duration-300 ${
                        remoteOnly
                          ? "bg-primary-600"
                          : "bg-gray-300 dark:bg-gray-600"
                      }`}
                    >
                      <div
                        className={`absolute top-0.5 left-0.5 w-5 h-5 bg-white rounded-full transition-transform duration-300 ${
                          remoteOnly ? "transform translate-x-6" : ""
                        }`}
                      ></div>
                    </div>
                    <span className="ml-3 text-gray-700 dark:text-gray-300 font-medium">
                      Remote Only
                    </span>
                  </label>

                  <button
                    onClick={resetFilters}
                    className="text-primary-600 dark:text-primary-400 hover:text-primary-700 dark:hover:text-primary-300 font-medium"
                  >
                    Clear All Filters
                  </button>
                </div>

                <div className="flex items-center space-x-4">
                  <span className="text-gray-600 dark:text-gray-400">
                    Sort by:
                  </span>
                  <select
                    className="px-3 py-2 border border-gray-200 dark:border-gray-600 rounded-lg bg-white dark:bg-gray-700 text-gray-900 dark:text-white focus:ring-2 focus:ring-primary-500 focus:border-primary-500"
                    value={sortBy}
                    onChange={(e) =>
                      updateUrlParams({ sort: e.target.value }, { resetPage: true })
                    }
                  >
                    <option value="recent">Most Recent</option>
                    <option value="salary-high">Salary: High to Low</option>
                    <option value="salary-low">Salary: Low to High</option>
                    <option value="company">Company A-Z</option>
                  </select>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>

      {/* Results */}
      <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-12">
        <div className="mb-8 flex justify-between items-center">
          <div>
            <h2 className="text-2xl font-bold text-gray-900 dark:text-white">
              {totalElements} Jobs Found
            </h2>
            <p className="text-gray-600 dark:text-gray-400">
              {jobs.length > 0
                ? `Showing ${rangeStart}-${rangeEnd} of ${totalElements} results`
                : `Showing 0 of ${totalElements} results`}
            </p>
          </div>
        </div>

        {/* Notification */}
        {notification && (
          <div
            className={`mb-6 p-4 rounded-xl border ${
              notification.type === "success"
                ? "bg-green-50 border-green-200 text-green-800 dark:bg-green-900/20 dark:border-green-800 dark:text-green-200"
                : "bg-red-50 border-red-200 text-red-800 dark:bg-red-900/20 dark:border-red-800 dark:text-red-200"
            }`}
          >
            <div className="flex items-center">
              <svg
                className="w-5 h-5 mr-2"
                fill="none"
                stroke="currentColor"
                viewBox="0 0 24 24"
              >
                {notification.type === "success" ? (
                  <path
                    strokeLinecap="round"
                    strokeLinejoin="round"
                    strokeWidth={2}
                    d="M5 13l4 4L19 7"
                  />
                ) : (
                  <path
                    strokeLinecap="round"
                    strokeLinejoin="round"
                    strokeWidth={2}
                    d="M12 9v2m0 4h.01m-6.938 4h13.856c1.54 0 2.502-1.667 1.732-2.5L12.732 4.5c-.77-.833-2.186-.833-2.954 0L2.857 16.5c-.77.833.192 2.5 1.732 2.5z"
                  />
                )}
              </svg>
              {notification.message}
            </div>
          </div>
        )}

        {/* Job Cards */}
        {loading ? (
          <div className="py-16 text-center bg-white dark:bg-gray-800 rounded-2xl border border-gray-200 dark:border-gray-700">
            <div className="animate-spin rounded-full h-12 w-12 border-2 border-gray-300 border-t-primary-600 mx-auto"></div>
            <p className="mt-4 text-gray-600 dark:text-gray-400">
              Loading jobs...
            </p>
          </div>
        ) : error ? (
          <div className="py-12 px-6 text-center bg-white dark:bg-gray-800 rounded-2xl border border-red-200 dark:border-red-800">
            <h3 className="text-xl font-bold text-gray-900 dark:text-white mb-2">
              Error Loading Jobs
            </h3>
            <p className="text-gray-600 dark:text-gray-400 mb-6">{error}</p>
            <button
              onClick={() => setRefreshTick((prev) => prev + 1)}
              className="px-5 py-2.5 bg-primary-600 hover:bg-primary-700 text-white rounded-xl font-semibold transition-colors"
            >
              Retry
            </button>
          </div>
        ) : jobs.length === 0 ? (
          <div className="py-12 px-6 text-center bg-white dark:bg-gray-800 rounded-2xl border border-gray-200 dark:border-gray-700">
            <h3 className="text-xl font-bold text-gray-900 dark:text-white mb-2">
              No matching jobs found
            </h3>
            <p className="text-gray-600 dark:text-gray-400 mb-6">
              Try adjusting your search keywords or filters.
            </p>
            <button
              onClick={resetFilters}
              className="px-5 py-2.5 bg-primary-600 hover:bg-primary-700 text-white rounded-xl font-semibold transition-colors"
            >
              Clear All Filters
            </button>
          </div>
        ) : (
        <div className="space-y-6">
          {jobs.map((job, index) => (
            <div
              key={job.id}
              className="group bg-white dark:bg-gray-800 backdrop-blur-xl rounded-3xl shadow-lg hover:shadow-2xl transition-all duration-300 p-8 border-2 border-gray-200 dark:border-gray-700 hover:border-primary-400 dark:hover:border-primary-600"
              style={{ animationDelay: `${index * 50}ms` }}
            >
              <div className="flex flex-col lg:flex-row lg:items-center justify-between">
                <div className="flex-1">
                  <div className="flex items-start space-x-4 mb-4">
                    <div className="p-3 bg-gradient-to-br from-gray-50 to-gray-100 dark:from-gray-700 dark:to-gray-800 rounded-2xl w-16 h-16 flex items-center justify-center group-hover:scale-110 transition-transform duration-300">
                      <img
                        src={job.companyLogo}
                        alt={`${job.company} logo`}
                        className="w-12 h-12 object-contain"
                        onError={(e) => {
                          e.target.style.display = "none";
                          e.target.nextSibling.style.display = "flex";
                        }}
                      />
                      <div className="text-xl font-bold text-primary-600 dark:text-primary-400 hidden w-12 h-12 items-center justify-center">
                        {(job.company || "").charAt(0)}
                      </div>
                    </div>
                    <div className="flex-1 min-w-0">
                      <Link to={`/jobs/${job.id}`} className="block mb-2">
                        <h3 className="text-xl font-bold text-gray-900 dark:text-white hover:text-primary-600 dark:hover:text-primary-400 transition-colors">
                          {job.title}
                        </h3>
                      </Link>
                      <div className="flex flex-wrap items-center text-gray-600 dark:text-gray-400 space-x-4 mb-3">
                        <span className="font-semibold">{job.company}</span>
                        <span>•</span>
                        <span className="flex items-center">
                          <svg
                            className="w-4 h-4 mr-1"
                            fill="none"
                            stroke="currentColor"
                            viewBox="0 0 24 24"
                          >
                            <path
                              strokeLinecap="round"
                              strokeLinejoin="round"
                              strokeWidth={2}
                              d="M17.657 16.657L13.414 20.9a1.998 1.998 0 01-2.827 0l-4.244-4.243a8 8 0 1111.314 0z"
                            />
                            <path
                              strokeLinecap="round"
                              strokeLinejoin="round"
                              strokeWidth={2}
                              d="M15 11a3 3 0 11-6 0 3 3 0 016 0z"
                            />
                          </svg>
                          {job.location}
                        </span>
                        <span>•</span>
                        <span>{job.jobType}</span>
                      </div>
                      <div className="flex flex-wrap gap-2 mb-4">
                        <span
                          className={`px-3 py-1 rounded-full text-xs font-semibold ${
                            job.workType === "Remote"
                              ? "bg-green-100 text-green-800 dark:bg-green-900/30 dark:text-green-300"
                              : job.workType === "Hybrid"
                              ? "bg-blue-100 text-blue-800 dark:bg-blue-900/30 dark:text-blue-300"
                              : "bg-gray-100 text-gray-800 dark:bg-gray-700 dark:text-gray-300"
                          }`}
                        >
                          {job.workType}
                        </span>
                        <span className="bg-primary-100 text-primary-800 dark:bg-primary-900/30 dark:text-primary-300 px-3 py-1 rounded-full text-xs font-semibold">
                          {job.category}
                        </span>
                        <span className="bg-purple-100 text-purple-800 dark:bg-purple-900/30 dark:text-purple-300 px-3 py-1 rounded-full text-xs font-semibold">
                          {job.experienceLevel}
                        </span>
                        {job.featured && (
                          <span className="bg-yellow-100 text-yellow-800 dark:bg-yellow-900/30 dark:text-yellow-300 px-3 py-1 rounded-full text-xs font-semibold">
                            ⭐ Featured
                          </span>
                        )}
                        {job.urgent && (
                          <span className="bg-red-100 text-red-800 dark:bg-red-900/30 dark:text-red-300 px-3 py-1 rounded-full text-xs font-semibold">
                            🔥 Urgent
                          </span>
                        )}
                      </div>
                    </div>
                  </div>
                </div>

                <div className="lg:text-right lg:ml-8">
                  <div className="text-2xl font-black bg-gradient-to-r from-primary-600 to-purple-600 bg-clip-text text-transparent mb-2">
                    {formatSalary(job.salary.min, job.salary.max)}
                  </div>
                  <div className="text-sm text-gray-500 dark:text-gray-400 mb-4">
                    {getTimeAgo(job.postedDate)} • {job.applicationsCount}{" "}
                    applicants
                  </div>

                  {/* Action Buttons */}
                  <div className="flex flex-col sm:flex-row lg:flex-col gap-2">
                    {!isEmployer && (
                      <>
                        {isJobApplied(job.id) ? (
                          <button
                            onClick={(e) => {
                              e.preventDefault();
                              e.stopPropagation();
                              handleWithdraw(job);
                            }}
                            className="px-4 py-2 rounded-xl font-semibold transition-colors text-sm border-2 border-red-200 dark:border-red-800 text-red-700 dark:text-red-400 hover:border-red-300 dark:hover:border-red-700 hover:bg-red-50 dark:hover:bg-red-900/20"
                          >
                            Withdraw
                          </button>
                        ) : (
                          <button
                            onClick={(e) => {
                              e.preventDefault();
                              e.stopPropagation();
                              if (!isAuthenticated) {
                                navigate("/login", {
                                  state: { from: { pathname: "/jobs" } },
                                });
                                return;
                              }
                              handleQuickApply(job);
                            }}
                            disabled={
                              isAuthenticated &&
                              isJobSeeker &&
                              !user?.profileComplete
                            }
                            className={`px-4 py-2 rounded-xl font-semibold transition-colors text-sm ${
                              isAuthenticated &&
                              isJobSeeker &&
                              !user?.profileComplete
                                ? "bg-gray-200 text-gray-600 dark:bg-gray-700 dark:text-gray-400 cursor-not-allowed"
                                : "bg-gradient-to-r from-primary-600 to-purple-600 text-white hover:from-primary-700 hover:to-purple-700"
                            }`}
                          >
                            {!isAuthenticated
                              ? "Login to Apply"
                              : !isJobSeeker
                              ? "Job Seekers Only"
                              : !user?.profileComplete
                              ? "Complete Profile"
                              : "Quick Apply"}
                          </button>
                        )}

                        <button
                          onClick={(e) => {
                            e.preventDefault();
                            e.stopPropagation();
                            if (!isAuthenticated) {
                              navigate("/login", {
                                state: { from: { pathname: "/jobs" } },
                              });
                              return;
                            }
                            handleSaveToggle(job);
                          }}
                          className={`px-4 py-2 rounded-xl font-semibold transition-colors text-sm border-2 ${
                            isJobSaved(job.id)
                              ? "border-red-500 bg-red-50 text-red-600 dark:bg-red-900/20 dark:text-red-400"
                              : !isAuthenticated || !isJobSeeker
                              ? "border-gray-200 text-gray-600 dark:border-gray-600 dark:text-gray-400"
                              : "border-gray-200 text-gray-700 dark:border-gray-600 dark:text-gray-300 hover:border-red-500 hover:text-red-600 dark:hover:text-red-400"
                          }`}
                        >
                          {isJobSaved(job.id)
                            ? "❤️ Saved"
                            : !isAuthenticated
                            ? "❤️ Login to Save"
                            : !isJobSeeker
                            ? "❤️ Job Seekers Only"
                            : "❤️ Save"}
                        </button>
                      </>
                    )}

                    <Link
                      to={`/jobs/${job.id}`}
                      className="px-4 py-2 border border-primary-600 text-primary-600 dark:text-primary-400 rounded-xl hover:bg-primary-50 dark:hover:bg-primary-900/20 transition-colors font-semibold text-center text-sm"
                    >
                      View Details
                    </Link>
                  </div>
                </div>
              </div>
            </div>
          ))}
        </div>
        )}

        {/* Pagination */}
        {!loading && !error && totalPages > 1 && (
          <div className="flex justify-center items-center mt-12 space-x-2">
            <button
              onClick={() => handlePageChange(currentPage - 1)}
              disabled={currentPage === 1}
              className="px-4 py-2 rounded-xl text-gray-600 dark:text-gray-400 hover:text-primary-600 dark:hover:text-primary-400 disabled:opacity-50 disabled:cursor-not-allowed"
            >
              <svg
                className="w-5 h-5"
                fill="none"
                stroke="currentColor"
                viewBox="0 0 24 24"
              >
                <path
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  strokeWidth={2}
                  d="M15 19l-7-7 7-7"
                />
              </svg>
            </button>

            {pageNumbers.map((pageNum) => (
              <button
                key={pageNum}
                onClick={() => handlePageChange(pageNum)}
                className={`px-4 py-2 rounded-xl font-semibold transition-colors ${
                  currentPage === pageNum
                    ? "bg-primary-600 text-white"
                    : "text-gray-600 dark:text-gray-400 hover:text-primary-600 dark:hover:text-primary-400 hover:bg-primary-50 dark:hover:bg-primary-900/20"
                }`}
              >
                {pageNum}
              </button>
            ))}

            <button
              onClick={() => handlePageChange(currentPage + 1)}
              disabled={currentPage >= totalPages}
              className="px-4 py-2 rounded-xl text-gray-600 dark:text-gray-400 hover:text-primary-600 dark:hover:text-primary-400 disabled:opacity-50 disabled:cursor-not-allowed"
            >
              <svg
                className="w-5 h-5"
                fill="none"
                stroke="currentColor"
                viewBox="0 0 24 24"
              >
                <path
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  strokeWidth={2}
                  d="M9 5l7 7-7 7"
                />
              </svg>
            </button>
          </div>
        )}
      </div>

      {/* Apply Job Modal */}
      <ApplyJobModal
        isOpen={showApplyModal}
        onClose={() => setShowApplyModal(false)}
        onConfirm={confirmApply}
        job={selectedJob}
        confirmText="Submit Application"
        cancelText="Cancel"
      />

      {/* Withdraw Confirmation Modal */}
      <ConfirmationModal
        isOpen={showWithdrawModal}
        onClose={() => setShowWithdrawModal(false)}
        onConfirm={confirmWithdraw}
        title="Withdraw Application?"
        message="Are you sure you want to withdraw your application? This action cannot be undone."
        confirmText="Yes, Withdraw"
        cancelText="Cancel"
        type="danger"
      />
    </div>
  );
};

export default Jobs;
