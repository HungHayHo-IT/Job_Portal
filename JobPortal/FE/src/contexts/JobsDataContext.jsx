import {
  createContext,
  useContext,
  useState,
  useEffect,
  useCallback,
  useRef,
} from "react";
import { fetchAllJobs } from "../services/companyService";

const JobsDataContext = createContext();

// Cache duration in milliseconds (5 minutes)
const CACHE_DURATION = 5 * 60 * 1000;

// Chỉ tự động tải /companies/public khi có màn hình thật sự cần danh sách toàn bộ job (lazy-load),
// tránh kéo 1 MB dữ liệu khi người dùng mở trực tiếp /jobs hoặc /jobs/:id.
export const useJobsData = ({ autoLoad = true } = {}) => {
  const context = useContext(JobsDataContext);
  if (!context) {
    throw new Error("useJobsData must be used within a JobsDataProvider");
  }
  const { ensureLoaded } = context;

  useEffect(() => {
    if (autoLoad) {
      ensureLoaded();
    }
  }, [autoLoad, ensureLoaded]);

  return context;
};

export const JobsDataProvider = ({ children }) => {
  const [jobs, setJobs] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [lastFetchTime, setLastFetchTime] = useState(null);
  const lastFetchTimeRef = useRef(null);
  const isFetchingRef = useRef(false);

  const loadJobs = useCallback(async (force = false) => {
    // Prevent multiple simultaneous fetches
    if (isFetchingRef.current) {
      return;
    }

    // Check cache validity
    const now = Date.now();
    const cacheValid =
      lastFetchTimeRef.current &&
      now - lastFetchTimeRef.current < CACHE_DURATION;

    if (!force && cacheValid) {
      return;
    }

    try {
      isFetchingRef.current = true;
      setLoading(true);
      const data = await fetchAllJobs();
      const fetchedAt = Date.now();
      setJobs(data);
      lastFetchTimeRef.current = fetchedAt;
      setLastFetchTime(fetchedAt);
      setError(null);
    } catch (err) {
      console.error("[JobsDataContext] Error loading jobs:", err);
      setError("Failed to load jobs. Please try again later.");
    } finally {
      setLoading(false);
      isFetchingRef.current = false;
    }
  }, []);

  // Chỉ làm mới ngầm nếu dữ liệu đã từng được tải bởi màn hình cần dùng.
  useEffect(() => {
    const interval = setInterval(() => {
      if (!document.hidden && lastFetchTimeRef.current !== null) {
        loadJobs();
      }
    }, CACHE_DURATION);

    return () => clearInterval(interval);
  }, [loadJobs]);

  // Chỉ làm mới khi quay lại tab nếu dữ liệu đã từng được tải.
  useEffect(() => {
    const handleFocus = () => {
      if (lastFetchTimeRef.current !== null) {
        loadJobs();
      }
    };

    window.addEventListener("focus", handleFocus);
    return () => window.removeEventListener("focus", handleFocus);
  }, [loadJobs]);

  const getJobById = (id) => {
    return jobs.find((job) => job.id === parseInt(id)) || null;
  };

  const getJobsByCompany = (companyId) => {
    return jobs.filter((job) => job.companyId === companyId);
  };

  const getJobsByCategory = (category) => {
    return jobs.filter((job) => job.category === category);
  };

  const forceRefresh = useCallback(async () => {
    await loadJobs(true);
  }, [loadJobs]);

  const updateJobApplicationsCount = (jobId, increment = true) => {
    setJobs((prevJobs) =>
      prevJobs.map((job) =>
        job.id === parseInt(jobId)
          ? {
              ...job,
              applicationsCount: increment
                ? (job.applicationsCount || 0) + 1
                : Math.max((job.applicationsCount || 0) - 1, 0),
            }
          : job
      )
    );
  };

  const getCacheAge = () => {
    if (!lastFetchTime) return null;
    return Math.floor((Date.now() - lastFetchTime) / 1000); // Age in seconds
  };

  const isCacheStale = () => {
    if (!lastFetchTime) return true;
    return Date.now() - lastFetchTime >= CACHE_DURATION;
  };

  const value = {
    jobs,
    loading,
    error,
    getJobById,
    getJobsByCompany,
    getJobsByCategory,
    refetch: loadJobs,
    ensureLoaded: loadJobs,
    forceRefresh,
    updateJobApplicationsCount,
    getCacheAge,
    isCacheStale,
    lastFetchTime,
    totalJobs: jobs.length,
  };

  return (
    <JobsDataContext.Provider value={value}>
      {children}
    </JobsDataContext.Provider>
  );
};
