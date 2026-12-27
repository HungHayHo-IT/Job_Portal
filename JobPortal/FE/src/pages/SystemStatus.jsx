import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import {
  Activity,
  AlertTriangle,
  ArrowRight,
  CheckCircle2,
  Database,
  Layers,
  Mail,
  RefreshCw,
  XCircle,
} from "lucide-react";
import httpClient from "../config/httpClient";
import { API_ENDPOINTS } from "../config/api";

const formatPercent = (ratio) => {
  const safe = Number.isFinite(ratio) ? ratio : 0;
  return `${(safe * 100).toFixed(1)}%`;
};

const formatCheckedAt = (value) => {
  if (!value) {
    return "Not yet checked";
  }
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return "Unknown time";
  }
  return new Intl.DateTimeFormat("en-US", {
    dateStyle: "medium",
    timeStyle: "medium",
  }).format(date);
};

const summarizeCaches = (caches = []) => {
  let hitCount = 0;
  let missCount = 0;
  let requestCount = 0;
  let estimatedSize = 0;
  for (const cache of caches) {
    hitCount += cache.hitCount || 0;
    missCount += cache.missCount || 0;
    requestCount += cache.requestCount || 0;
    estimatedSize += cache.estimatedSize || 0;
  }
  const hitRate = requestCount === 0 ? 0 : hitCount / requestCount;
  return { hitCount, missCount, requestCount, estimatedSize, hitRate };
};

const StatusPill = ({ isUp, upLabel = "UP", downLabel = "DOWN" }) => (
  <span
    className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-xs font-semibold ${
      isUp
        ? "border-emerald-200 bg-emerald-50 text-emerald-700 dark:border-emerald-800 dark:bg-emerald-900/30 dark:text-emerald-300"
        : "border-red-200 bg-red-50 text-red-700 dark:border-red-800 dark:bg-red-900/30 dark:text-red-300"
    }`}
  >
    {isUp ? (
      <CheckCircle2 className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
    ) : (
      <XCircle className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
    )}
    <span>{isUp ? upLabel : downLabel}</span>
  </span>
);

const StatusSkeleton = () => (
  <div
    role="status"
    aria-busy="true"
    aria-label="Loading system status"
    className="space-y-6"
  >
    <div className="grid grid-cols-1 gap-4 md:grid-cols-3">
      {[0, 1, 2].map((idx) => (
        <div
          key={idx}
          className="h-32 animate-pulse rounded-2xl border border-gray-200 bg-gray-100 dark:border-gray-700 dark:bg-gray-800"
        />
      ))}
    </div>
    <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
      {[0, 1, 2, 3].map((idx) => (
        <div
          key={idx}
          className="h-36 animate-pulse rounded-2xl border border-gray-200 bg-gray-100 dark:border-gray-700 dark:bg-gray-800"
        />
      ))}
    </div>
  </div>
);

const SummaryRow = ({ database, cacheSummary, outbox }) => {
  const dbUp = database?.status === "UP";
  return (
    <div className="grid grid-cols-1 gap-4 md:grid-cols-3">
      <div className="rounded-2xl border border-gray-200 bg-white p-5 dark:border-gray-700 dark:bg-gray-800">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2 text-sm font-semibold text-gray-700 dark:text-gray-200">
            <Database
              className="h-4 w-4 text-blue-600 dark:text-blue-400"
              aria-hidden="true"
            />
            <span>Database</span>
          </div>
          <StatusPill isUp={dbUp} />
        </div>
        <div className="mt-4 text-3xl font-bold text-gray-900 dark:text-gray-100">
          {database?.responseTimeMs ?? 0} ms
        </div>
        <p className="mt-1 text-xs text-gray-500 dark:text-gray-400">
          Round-trip probe latency
        </p>
      </div>

      <div className="rounded-2xl border border-gray-200 bg-white p-5 dark:border-gray-700 dark:bg-gray-800">
        <div className="flex items-center gap-2 text-sm font-semibold text-gray-700 dark:text-gray-200">
          <Layers
            className="h-4 w-4 text-blue-600 dark:text-blue-400"
            aria-hidden="true"
          />
          <span>Caffeine Cache</span>
        </div>
        <div className="mt-4 text-3xl font-bold text-gray-900 dark:text-gray-100">
          {formatPercent(cacheSummary.hitRate)}
        </div>
        <p className="mt-1 text-xs text-gray-500 dark:text-gray-400">
          {cacheSummary.hitCount} hits / {cacheSummary.missCount} misses (
          {cacheSummary.requestCount} requests, {cacheSummary.estimatedSize}{" "}
          entries)
        </p>
      </div>

      <div className="rounded-2xl border border-gray-200 bg-white p-5 dark:border-gray-700 dark:bg-gray-800">
        <div className="flex items-center gap-2 text-sm font-semibold text-gray-700 dark:text-gray-200">
          <Mail
            className="h-4 w-4 text-blue-600 dark:text-blue-400"
            aria-hidden="true"
          />
          <span>Transactional Outbox</span>
        </div>
        {outbox ? (
          <>
            <div className="mt-4 text-3xl font-bold text-gray-900 dark:text-gray-100">
              {outbox.total}
            </div>
            <p className="mt-1 text-xs text-gray-500 dark:text-gray-400">
              {outbox.sent} sent · {outbox.pending} pending · {outbox.failed}{" "}
              failed
            </p>
          </>
        ) : (
          <p className="mt-4 text-sm font-medium text-amber-700 dark:text-amber-300">
            Unavailable while database is down
          </p>
        )}
      </div>
    </div>
  );
};

const CacheSection = ({ caches = [] }) => (
  <section aria-labelledby="cache-metrics-heading" className="space-y-4">
    <h2
      id="cache-metrics-heading"
      className="text-lg font-bold text-gray-900 dark:text-gray-100"
    >
      Caffeine Cache Details
    </h2>
    <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
      {caches.map((cache) => {
        const pct = Math.min(
          100,
          Math.max(0, Math.round((cache.hitRate || 0) * 1000) / 10)
        );
        return (
          <div
            key={cache.name}
            className="rounded-2xl border border-gray-200 bg-white p-5 dark:border-gray-700 dark:bg-gray-800"
          >
            <div className="flex items-center justify-between gap-2">
              <span className="font-mono text-sm font-semibold text-gray-900 dark:text-gray-100">
                {cache.name}
              </span>
              <span className="text-sm font-bold text-blue-700 dark:text-blue-300">
                {formatPercent(cache.hitRate)}
              </span>
            </div>
            <div
              role="progressbar"
              aria-label={`${cache.name} cache hit rate`}
              aria-valuenow={pct}
              aria-valuemin={0}
              aria-valuemax={100}
              className="mt-3 h-2 w-full overflow-hidden rounded-full bg-gray-200 dark:bg-gray-700"
            >
              <div
                className="h-full rounded-full bg-blue-600 transition-all duration-300 dark:bg-blue-400"
                style={{ width: `${pct}%` }}
              />
            </div>
            <dl className="mt-4 grid grid-cols-4 gap-2 text-center text-xs">
              <div className="rounded-lg border border-gray-100 bg-gray-50 p-2 dark:border-gray-700 dark:bg-gray-900/50">
                <dt className="text-gray-500 dark:text-gray-400">Hits</dt>
                <dd className="mt-0.5 font-semibold text-gray-900 dark:text-gray-100">
                  {cache.hitCount}
                </dd>
              </div>
              <div className="rounded-lg border border-gray-100 bg-gray-50 p-2 dark:border-gray-700 dark:bg-gray-900/50">
                <dt className="text-gray-500 dark:text-gray-400">Misses</dt>
                <dd className="mt-0.5 font-semibold text-gray-900 dark:text-gray-100">
                  {cache.missCount}
                </dd>
              </div>
              <div className="rounded-lg border border-gray-100 bg-gray-50 p-2 dark:border-gray-700 dark:bg-gray-900/50">
                <dt className="text-gray-500 dark:text-gray-400">Requests</dt>
                <dd className="mt-0.5 font-semibold text-gray-900 dark:text-gray-100">
                  {cache.requestCount}
                </dd>
              </div>
              <div className="rounded-lg border border-gray-100 bg-gray-50 p-2 dark:border-gray-700 dark:bg-gray-900/50">
                <dt className="text-gray-500 dark:text-gray-400">Entries</dt>
                <dd className="mt-0.5 font-semibold text-gray-900 dark:text-gray-100">
                  {cache.estimatedSize}
                </dd>
              </div>
            </dl>
          </div>
        );
      })}
    </div>
  </section>
);

const OUTBOX_CARDS = [
  {
    key: "pending",
    label: "PENDING",
    colorClass:
      "border-amber-200 bg-amber-50 text-amber-800 dark:border-amber-800 dark:bg-amber-900/20 dark:text-amber-300",
  },
  {
    key: "processing",
    label: "PROCESSING",
    colorClass:
      "border-blue-200 bg-blue-50 text-blue-800 dark:border-blue-800 dark:bg-blue-900/20 dark:text-blue-300",
  },
  {
    key: "sent",
    label: "SENT",
    colorClass:
      "border-emerald-200 bg-emerald-50 text-emerald-800 dark:border-emerald-800 dark:bg-emerald-900/20 dark:text-emerald-300",
  },
  {
    key: "failed",
    label: "FAILED",
    colorClass:
      "border-red-200 bg-red-50 text-red-800 dark:border-red-800 dark:bg-red-900/20 dark:text-red-300",
  },
];

const OutboxSection = ({ outbox }) => (
  <section aria-labelledby="outbox-metrics-heading" className="space-y-4">
    <h2
      id="outbox-metrics-heading"
      className="text-lg font-bold text-gray-900 dark:text-gray-100"
    >
      Outbox Events by Status
    </h2>
    {outbox ? (
      <div className="grid grid-cols-2 gap-4 md:grid-cols-4">
        {OUTBOX_CARDS.map((card) => (
          <div
            key={card.key}
            className={`rounded-2xl border p-5 ${card.colorClass}`}
          >
            <div className="text-xs font-semibold tracking-wide">
              {card.label}
            </div>
            <div className="mt-2 text-3xl font-bold">
              {outbox[card.key] ?? 0}
            </div>
          </div>
        ))}
      </div>
    ) : (
      <div
        role="status"
        className="flex items-center gap-2.5 rounded-2xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-900 dark:border-amber-800 dark:bg-amber-900/30 dark:text-amber-200"
      >
        <AlertTriangle className="h-4 w-4 shrink-0" aria-hidden="true" />
        <span>
          Outbox event counts are temporarily unavailable while the database is
          down.
        </span>
      </div>
    )}
  </section>
);

const SystemStatus = () => {
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [reloadTick, setReloadTick] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError(null);

    httpClient
      .get(API_ENDPOINTS.SYSTEM_STATUS, { signal: controller.signal })
      .then((response) => setData(response.data))
      .catch((err) => {
        if (err?.name === "CanceledError" || err?.code === "ERR_CANCELED") {
          return;
        }
        setError(
          err?.response?.data?.message ||
            "Failed to load live system status. Please try again."
        );
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setLoading(false);
        }
      });

    return () => controller.abort();
  }, [reloadTick]);

  const isOperational = data?.status === "UP";
  const cacheSummary = summarizeCaches(data?.caches);

  return (
    <div className="min-h-[calc(100vh-5rem)] bg-gray-50 py-10 dark:bg-gray-900">
      <div className="mx-auto max-w-6xl space-y-6 px-4 sm:px-6 lg:px-8">
        <header className="rounded-2xl border border-gray-200 bg-white p-6 dark:border-gray-700 dark:bg-gray-800">
          <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
            <div>
              <div className="flex flex-wrap items-center gap-3">
                <Activity
                  className="h-6 w-6 text-blue-600 dark:text-blue-400"
                  aria-hidden="true"
                />
                <h1 className="text-2xl font-bold text-gray-900 dark:text-gray-100">
                  System Status
                </h1>
                {data && (
                  <StatusPill
                    isUp={isOperational}
                    upLabel="Operational"
                    downLabel="Degraded"
                  />
                )}
              </div>
              <p className="mt-2 text-sm text-gray-600 dark:text-gray-400">
                Live health snapshot for MySQL, Caffeine caches, and the
                transactional outbox queue.
              </p>
              <p className="mt-1 text-xs text-gray-500 dark:text-gray-400">
                Last checked: {formatCheckedAt(data?.checkedAt)}
              </p>
            </div>
            <div className="flex flex-wrap items-center gap-2.5">
              <button
                type="button"
                onClick={() => setReloadTick((n) => n + 1)}
                disabled={loading}
                className="inline-flex items-center gap-2 rounded-xl border border-gray-300 bg-white px-4 py-2 text-sm font-semibold text-gray-700 transition-colors hover:bg-gray-100 disabled:cursor-not-allowed disabled:opacity-60 dark:border-gray-600 dark:bg-gray-700 dark:text-gray-200 dark:hover:bg-gray-600"
              >
                <RefreshCw
                  className={`h-4 w-4 ${loading ? "animate-spin" : ""}`}
                  aria-hidden="true"
                />
                <span>Refresh</span>
              </button>
              <Link
                to="/jobs"
                className="inline-flex items-center gap-1.5 rounded-xl bg-blue-600 px-4 py-2 text-sm font-semibold text-white transition-colors hover:bg-blue-700"
              >
                <span>Browse Jobs</span>
                <ArrowRight className="h-4 w-4" aria-hidden="true" />
              </Link>
            </div>
          </div>
        </header>

        {error && (
          <div
            role="alert"
            className="flex flex-col items-start justify-between gap-3 rounded-2xl border border-red-200 bg-red-50 p-4 text-sm text-red-800 dark:border-red-800 dark:bg-red-900/20 dark:text-red-300 sm:flex-row sm:items-center"
          >
            <span>{error}</span>
            <button
              type="button"
              onClick={() => setReloadTick((n) => n + 1)}
              className="rounded-lg border border-red-300 bg-white px-3 py-1.5 text-xs font-semibold text-red-700 transition-colors hover:bg-red-100 dark:border-red-700 dark:bg-gray-800 dark:text-red-300 dark:hover:bg-red-900/40"
            >
              Try Again
            </button>
          </div>
        )}

        {!data && loading ? (
          <StatusSkeleton />
        ) : (
          data && (
            <>
              <SummaryRow
                database={data.database}
                cacheSummary={cacheSummary}
                outbox={data.outbox}
              />
              <CacheSection caches={data.caches} />
              <OutboxSection outbox={data.outbox} />
            </>
          )
        )}
      </div>
    </div>
  );
};

export default SystemStatus;
