import { useEffect, useState } from "react";
import {
  ArrowRight,
  Calendar,
  CheckCircle2,
  CircleDot,
  Clock,
  Eye,
  RefreshCw,
  User,
  XCircle,
} from "lucide-react";
import {
  getEmployerApplicationTimeline,
  getJobSeekerApplicationTimeline,
} from "../services/jobApplicationService";

const PIPELINE_STAGES = ["PENDING", "IN_REVIEW", "INTERVIEW", "HIRED"];

const STATUS_META = {
  PENDING: {
    label: "Pending",
    icon: Clock,
    badge:
      "border-blue-200 bg-blue-50 text-blue-800 dark:border-blue-800 dark:bg-blue-900/30 dark:text-blue-300",
    dot: "border-blue-300 bg-blue-50 text-blue-700 dark:border-blue-700 dark:bg-blue-900/40 dark:text-blue-300",
  },
  IN_REVIEW: {
    label: "In Review",
    icon: Eye,
    badge:
      "border-amber-200 bg-amber-50 text-amber-800 dark:border-amber-800 dark:bg-amber-900/30 dark:text-amber-300",
    dot: "border-amber-300 bg-amber-50 text-amber-700 dark:border-amber-700 dark:bg-amber-900/40 dark:text-amber-300",
  },
  INTERVIEW: {
    label: "Interview",
    icon: Calendar,
    badge:
      "border-purple-200 bg-purple-50 text-purple-800 dark:border-purple-800 dark:bg-purple-900/30 dark:text-purple-300",
    dot: "border-purple-300 bg-purple-50 text-purple-700 dark:border-purple-700 dark:bg-purple-900/40 dark:text-purple-300",
  },
  HIRED: {
    label: "Hired",
    icon: CheckCircle2,
    badge:
      "border-green-200 bg-green-50 text-green-800 dark:border-green-800 dark:bg-green-900/30 dark:text-green-300",
    dot: "border-green-300 bg-green-50 text-green-700 dark:border-green-700 dark:bg-green-900/40 dark:text-green-300",
  },
  REJECTED: {
    label: "Rejected",
    icon: XCircle,
    badge:
      "border-red-200 bg-red-50 text-red-800 dark:border-red-800 dark:bg-red-900/30 dark:text-red-300",
    dot: "border-red-300 bg-red-50 text-red-700 dark:border-red-700 dark:bg-red-900/40 dark:text-red-300",
  },
};

const DEFAULT_META = {
  label: "Updated",
  icon: CircleDot,
  badge:
    "border-gray-200 bg-gray-100 text-gray-800 dark:border-gray-600 dark:bg-gray-700 dark:text-gray-200",
  dot: "border-gray-300 bg-gray-100 text-gray-700 dark:border-gray-600 dark:bg-gray-700 dark:text-gray-200",
};

const getStatusMeta = (status) => {
  const key = status ? String(status).toUpperCase() : "";
  return (
    STATUS_META[key] || { ...DEFAULT_META, label: key || DEFAULT_META.label }
  );
};

const formatTimestamp = (value) => {
  if (!value) return "Unknown time";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "Unknown time";
  return new Intl.DateTimeFormat("en-US", {
    dateStyle: "medium",
    timeStyle: "short",
  }).format(date);
};

const StatusBadge = ({ status }) => {
  const meta = getStatusMeta(status);
  const Icon = meta.icon;
  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-xs font-semibold ${meta.badge}`}
    >
      <Icon className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
      <span>{meta.label}</span>
    </span>
  );
};

const ApplicationTimeline = ({
  applicationId,
  viewerRole = "jobseeker",
  currentStatus,
  refreshKey = 0,
}) => {
  const [events, setEvents] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [reloadTick, setReloadTick] = useState(0);

  useEffect(() => {
    if (!applicationId) {
      setEvents([]);
      setLoading(false);
      setError(null);
      return undefined;
    }

    const controller = new AbortController();
    setLoading(true);
    setError(null);

    const request =
      viewerRole === "employer"
        ? getEmployerApplicationTimeline(applicationId, controller.signal)
        : getJobSeekerApplicationTimeline(applicationId, controller.signal);

    request
      .then((data) => setEvents(Array.isArray(data) ? data : []))
      .catch((err) => {
        if (err?.name === "CanceledError" || err?.code === "ERR_CANCELED")
          return;
        setError(
          err?.response?.data?.message || "Failed to load application timeline."
        );
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });

    return () => controller.abort();
  }, [applicationId, viewerRole, refreshKey, reloadTick]);

  const latestStatus = (
    events[events.length - 1]?.toStatus ||
    currentStatus ||
    ""
  ).toUpperCase();
  const visitedStatuses = new Set(
    events
      .map((item) => String(item.toStatus || "").toUpperCase())
      .filter(Boolean)
  );
  if (latestStatus) visitedStatuses.add(latestStatus);
  const currentStageIndex = PIPELINE_STAGES.indexOf(latestStatus);

  return (
    <section
      aria-label="Application Timeline"
      className="rounded-2xl border border-gray-200 bg-gray-50 p-4 dark:border-gray-700 dark:bg-gray-900/60 sm:p-5"
    >
      <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-2">
          <h3 className="text-base font-bold text-gray-900 dark:text-gray-100">
            Application Timeline
          </h3>
          {!loading && !error && (
            <span className="rounded-full border border-gray-200 bg-white px-2.5 py-0.5 text-xs font-medium text-gray-600 dark:border-gray-700 dark:bg-gray-800 dark:text-gray-300">
              {events.length} {events.length === 1 ? "update" : "updates"}
            </span>
          )}
        </div>
        <button
          type="button"
          onClick={() => setReloadTick((n) => n + 1)}
          disabled={loading}
          className="inline-flex items-center gap-1.5 rounded-xl border border-gray-300 bg-white px-3 py-1.5 text-xs font-semibold text-gray-700 transition-colors hover:bg-gray-100 disabled:cursor-not-allowed disabled:opacity-60 dark:border-gray-600 dark:bg-gray-800 dark:text-gray-200 dark:hover:bg-gray-700"
        >
          <RefreshCw
            className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`}
            aria-hidden="true"
          />
          <span>Refresh</span>
        </button>
      </div>

      <div
        className="mb-4 flex flex-wrap items-center gap-2"
        aria-label="Stage summary"
      >
        {PIPELINE_STAGES.map((stage, index) => {
          const meta = getStatusMeta(stage);
          const StageIcon = meta.icon;
          const isCurrent = latestStatus === stage;
          const isReached =
            isCurrent ||
            visitedStatuses.has(stage) ||
            (currentStageIndex > -1 && index < currentStageIndex);
          const pillClass = isCurrent
            ? meta.badge
            : isReached
              ? "border-primary-200 bg-primary-50 text-primary-800 dark:border-primary-800 dark:bg-primary-900/20 dark:text-primary-300"
              : "border-gray-200 bg-white text-gray-500 dark:border-gray-700 dark:bg-gray-800 dark:text-gray-400";
          return (
            <span
              key={stage}
              aria-current={isCurrent ? "step" : undefined}
              className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-1 text-xs font-semibold ${pillClass}`}
            >
              <StageIcon className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
              <span>{meta.label}</span>
            </span>
          );
        })}
        {latestStatus === "REJECTED" && (
          <span aria-current="step">
            <StatusBadge status="REJECTED" />
          </span>
        )}
      </div>

      {loading ? (
        <div
          role="status"
          aria-busy="true"
          aria-label="Loading application timeline"
          className="space-y-3"
        >
          {[0, 1, 2].map((idx) => (
            <div
              key={idx}
              className="h-16 animate-pulse rounded-xl border border-gray-200 bg-gray-200/70 dark:border-gray-700 dark:bg-gray-800"
            />
          ))}
        </div>
      ) : error ? (
        <div
          role="alert"
          className="flex flex-col items-start justify-between gap-3 rounded-xl border border-red-200 bg-red-50 p-4 text-sm text-red-800 dark:border-red-800 dark:bg-red-900/20 dark:text-red-300 sm:flex-row sm:items-center"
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
      ) : events.length === 0 ? (
        <div
          role="status"
          className="rounded-xl border border-gray-200 bg-white p-4 text-sm text-gray-600 dark:border-gray-700 dark:bg-gray-800 dark:text-gray-300"
        >
          No status history recorded yet.
        </div>
      ) : (
        <ol aria-label="Application status history" className="space-y-3">
          {events.map((item, index) => {
            const meta = getStatusMeta(item.toStatus);
            const DotIcon = meta.icon;
            const isLast = index === events.length - 1;
            const hasNote = Boolean(item.note && item.note.trim());
            return (
              <li
                key={item.id ?? `${item.toStatus}-${index}`}
                className="flex gap-3"
              >
                <div className="flex flex-col items-center">
                  <span
                    className={`flex h-8 w-8 shrink-0 items-center justify-center rounded-full border ${meta.dot}`}
                  >
                    <DotIcon className="h-4 w-4" aria-hidden="true" />
                  </span>
                  {!isLast && (
                    <span
                      className="mt-1 w-0.5 flex-1 bg-gray-200 dark:bg-gray-700"
                      aria-hidden="true"
                    />
                  )}
                </div>
                <div className="min-w-0 flex-1 rounded-xl border border-gray-200 bg-white p-3.5 dark:border-gray-700 dark:bg-gray-800 sm:p-4">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex flex-wrap items-center gap-2">
                      {item.fromStatus ? (
                        <>
                          <StatusBadge status={item.fromStatus} />
                          <ArrowRight
                            className="h-3.5 w-3.5 text-gray-400 dark:text-gray-500"
                            aria-hidden="true"
                          />
                          <StatusBadge status={item.toStatus} />
                        </>
                      ) : (
                        <>
                          <span className="text-xs font-semibold text-gray-600 dark:text-gray-300">
                            Submitted
                          </span>
                          <StatusBadge status={item.toStatus} />
                        </>
                      )}
                    </div>
                    <time
                      dateTime={item.createdAt}
                      className="text-xs text-gray-500 dark:text-gray-400"
                    >
                      {formatTimestamp(item.createdAt)}
                    </time>
                  </div>
                  {hasNote && (
                    <p className="mt-2 whitespace-pre-wrap break-words text-sm text-gray-700 dark:text-gray-300">
                      {item.note}
                    </p>
                  )}
                  <div className="mt-2 flex items-center gap-1.5 text-xs text-gray-500 dark:text-gray-400">
                    <User className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
                    <span className="break-all">
                      Updated by {item.changedBy || "SYSTEM"}
                    </span>
                  </div>
                </div>
              </li>
            );
          })}
        </ol>
      )}
    </section>
  );
};

export default ApplicationTimeline;
