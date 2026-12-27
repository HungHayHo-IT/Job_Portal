import {
  createContext,
  useContext,
  useState,
  useEffect,
  useCallback,
  useRef,
} from "react";
import { fetchCompanies } from "../services/companyService";

const CompaniesContext = createContext();

// Cache duration in milliseconds (5 minutes)
const CACHE_DURATION = 5 * 60 * 1000;

// Chỉ tự động tải /companies/public khi có màn hình cần dữ liệu công ty (lazy-load),
// tránh chặn trang /jobs và /jobs/:id bằng payload 1 MB không cần thiết.
export const useCompanies = ({ autoLoad = true } = {}) => {
  const context = useContext(CompaniesContext);
  if (!context) {
    throw new Error("useCompanies must be used within a CompaniesProvider");
  }
  const { ensureLoaded } = context;

  useEffect(() => {
    if (autoLoad) {
      ensureLoaded();
    }
  }, [autoLoad, ensureLoaded]);

  return context;
};

export const CompaniesProvider = ({ children }) => {
  const [companies, setCompanies] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [lastFetchTime, setLastFetchTime] = useState(null);
  const lastFetchTimeRef = useRef(null);
  const isFetchingRef = useRef(false);

  const loadCompanies = useCallback(async (force = false) => {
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
      const data = await fetchCompanies();
      const fetchedAt = Date.now();
      setCompanies(data);
      lastFetchTimeRef.current = fetchedAt;
      setLastFetchTime(fetchedAt);
      setError(null);
    } catch (err) {
      console.error("Error loading companies:", err);
      setError("Failed to load companies. Please try again later.");
    } finally {
      setLoading(false);
      isFetchingRef.current = false;
    }
  }, []);

  // Chỉ làm mới ngầm nếu dữ liệu công ty đã từng được tải.
  useEffect(() => {
    const interval = setInterval(() => {
      if (!document.hidden && lastFetchTimeRef.current !== null) {
        loadCompanies();
      }
    }, CACHE_DURATION);

    return () => clearInterval(interval);
  }, [loadCompanies]);

  // Chỉ làm mới khi quay lại tab nếu dữ liệu công ty đã từng được tải.
  useEffect(() => {
    const handleFocus = () => {
      if (lastFetchTimeRef.current !== null) {
        loadCompanies();
      }
    };

    window.addEventListener("focus", handleFocus);
    return () => window.removeEventListener("focus", handleFocus);
  }, [loadCompanies]);

  const getCompanyByName = (name) => {
    return (
      companies.find(
        (c) =>
          c.name.toLowerCase().replace(/[^a-z0-9]/g, "") ===
          name.toLowerCase().replace(/[^a-z0-9]/g, "")
      ) || null
    );
  };

  const getCompanyById = (id) => {
    return companies.find((c) => c.id === id) || null;
  };

  const forceRefresh = useCallback(async () => {
    await loadCompanies(true);
  }, [loadCompanies]);

  const getCacheAge = () => {
    if (!lastFetchTime) return null;
    return Math.floor((Date.now() - lastFetchTime) / 1000); // Age in seconds
  };

  const isCacheStale = () => {
    if (!lastFetchTime) return true;
    return Date.now() - lastFetchTime >= CACHE_DURATION;
  };

  const value = {
    companies,
    loading,
    error,
    getCompanyByName,
    getCompanyById,
    refetch: loadCompanies,
    ensureLoaded: loadCompanies,
    forceRefresh,
    getCacheAge,
    isCacheStale,
    lastFetchTime,
  };

  return (
    <CompaniesContext.Provider value={value}>
      {children}
    </CompaniesContext.Provider>
  );
};
