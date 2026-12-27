import { useState, useEffect } from "react";
import { Link, useNavigate, useLocation } from "react-router-dom";
import { useAuth } from "../context/AuthContext";
import { useTheme } from "../context/ThemeContext";

const DEMO_ACCOUNTS = [
  {
    type: "jobSeeker",
    label: "Job Seeker",
    email: "john@gmail.com",
    password: "EazyBytes@1803",
    userType: "jobSeeker",
    description: "Browse jobs, apply & view timeline",
    badgeClass:
      "bg-blue-50 text-blue-700 border-blue-200 dark:bg-blue-900/30 dark:text-blue-300 dark:border-blue-800",
  },
  {
    type: "employer",
    label: "Employer",
    email: "sanjana@gmail.com",
    password: "EazyBytes@1803",
    userType: "employer",
    description: "TechCorp Inc. · Manage jobs & applicants",
    badgeClass:
      "bg-purple-50 text-purple-700 border-purple-200 dark:bg-purple-900/30 dark:text-purple-300 dark:border-purple-800",
  },
  {
    type: "admin",
    label: "Admin",
    email: "admin@gmail.com",
    password: "EazyBytes@1803",
    userType: "admin",
    description: "Manage companies, employers & messages",
    badgeClass:
      "bg-emerald-50 text-emerald-700 border-emerald-200 dark:bg-emerald-900/30 dark:text-emerald-300 dark:border-emerald-800",
  },
];

const ROLE_DEFAULT_ROUTE = {
  ROLE_JOB_SEEKER: "/applied-jobs",
  ROLE_EMPLOYER: "/employer/jobs",
  ROLE_ADMIN: "/admin",
};

const DemoCredentialsSection = ({
  isLoading,
  activeDemoType,
  onQuickLogin,
}) => (
  <div className="mb-6 rounded-2xl border border-gray-200 bg-gray-50 p-4 dark:border-gray-700 dark:bg-gray-900/50">
    <div className="mb-3">
      <h2 className="text-sm font-semibold text-gray-900 dark:text-gray-100">
        Quick 1-Click Demo Login
      </h2>
      <p className="text-xs text-gray-600 dark:text-gray-400">
        Select a role to fill credentials and sign in right away.
      </p>
    </div>
    <div className="space-y-2">
      {DEMO_ACCOUNTS.map((account) => {
        const isCurrent = activeDemoType === account.type;
        return (
          <button
            key={account.type}
            type="button"
            disabled={isLoading}
            onClick={() => onQuickLogin(account)}
            className="w-full rounded-xl border border-gray-200 bg-white px-3.5 py-2.5 text-left transition-colors hover:bg-gray-100 disabled:cursor-not-allowed disabled:opacity-60 dark:border-gray-700 dark:bg-gray-800 dark:hover:bg-gray-700"
          >
            <div className="flex items-center justify-between gap-2">
              <span
                className={`inline-flex items-center rounded-full border px-2 py-0.5 text-xs font-semibold ${account.badgeClass}`}
              >
                {account.label}
              </span>
              <span className="text-xs font-semibold text-primary-600 dark:text-primary-400">
                {isCurrent ? "Signing in..." : "Sign in"}
              </span>
            </div>
            <div className="mt-1.5 text-xs font-medium text-gray-800 dark:text-gray-200">
              {account.email}
            </div>
            <div className="text-xs text-gray-500 dark:text-gray-400">
              {account.description}
            </div>
          </button>
        );
      })}
    </div>
  </div>
);

const StatusBanner = ({ isDark, type, message }) => {
  const isSuccess = type === "success";
  const colorClass = isSuccess
    ? isDark
      ? "bg-green-900/30 border border-green-700 text-green-300"
      : "bg-green-50 border border-green-200 text-green-700"
    : isDark
      ? "bg-red-900/30 border border-red-700 text-red-300"
      : "bg-red-50 border border-red-200 text-red-700";

  return (
    <div className={`p-4 rounded-xl text-sm font-medium ${colorClass}`}>
      <div className="flex items-center space-x-2">
        <svg
          className="w-5 h-5 flex-shrink-0"
          fill="currentColor"
          viewBox="0 0 20 20"
        >
          <path
            fillRule="evenodd"
            d={
              isSuccess
                ? "M10 18a8 8 0 100-16 8 8 0 000 16zm3.707-9.293a1 1 0 00-1.414-1.414L9 10.586 7.707 9.293a1 1 0 00-1.414 1.414l2 2a1 1 0 001.414 0l4-4z"
                : "M10 18a8 8 0 100-16 8 8 0 000 16zM8.707 7.293a1 1 0 00-1.414 1.414L8.586 10l-1.293 1.293a1 1 0 101.414 1.414L10 11.414l1.293 1.293a1 1 0 001.414-1.414L11.414 10l1.293-1.293a1 1 0 00-1.414-1.414L10 8.586 8.707 7.293z"
            }
            clipRule="evenodd"
          />
        </svg>
        <span>{message}</span>
      </div>
    </div>
  );
};

const Login = () => {
  const [formData, setFormData] = useState({
    email: "",
    password: "",
    userType: "jobSeeker",
  });
  const [error, setError] = useState("");
  const [successMessage, setSuccessMessage] = useState("");
  const [activeDemoType, setActiveDemoType] = useState(null);

  const { login, isLoading } = useAuth();
  const { theme } = useTheme();
  const navigate = useNavigate();
  const location = useLocation();
  const isDark = theme === "dark";
  const fromPath = location.state?.from?.pathname;

  useEffect(() => {
    if (location.state?.message) {
      setSuccessMessage(location.state.message);
      setTimeout(() => {
        window.history.replaceState({}, document.title);
      }, 100);
    }
  }, [location]);

  const ROLE_ROUTE_RULES = [
    { prefix: "/admin", role: "ROLE_ADMIN" },
    { prefix: "/employer", role: "ROLE_EMPLOYER" },
    { prefix: "/post-job", role: "ROLE_EMPLOYER" },
    { prefix: "/job-applicants", role: "ROLE_EMPLOYER" },
    { prefix: "/applied-jobs", role: "ROLE_JOB_SEEKER" },
    { prefix: "/saved-jobs", role: "ROLE_JOB_SEEKER" },
    { prefix: "/profile", role: "ROLE_JOB_SEEKER" },
  ];

  const isPathAllowedForRole = (path, role) => {
    if (!path) {
      return false;
    }
    const rule = ROLE_ROUTE_RULES.find((item) => path.startsWith(item.prefix));
    return !rule || rule.role === role;
  };

  const navigateAfterLogin = (role, preferDefault = false) => {
    const target =
      preferDefault || !isPathAllowedForRole(fromPath, role)
        ? ROLE_DEFAULT_ROUTE[role] || "/"
        : fromPath;
    navigate(target, { replace: true });
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError("");
    const result = await login(formData.email, formData.password);
    if (result.success) {
      navigateAfterLogin(result.user?.role, false);
    } else {
      setError(result.error);
    }
  };

  const handleDemoLogin = async (account) => {
    if (isLoading) {
      return;
    }
    setActiveDemoType(account.type);
    setError("");
    setSuccessMessage("");
    setFormData({
      email: account.email,
      password: account.password,
      userType: account.userType,
    });
    const result = await login(account.email, account.password);
    setActiveDemoType(null);
    if (result.success) {
      navigateAfterLogin(result.user?.role, true);
    } else {
      setError(result.error);
    }
  };

  const handleChange = (e) => {
    setFormData((prev) => ({ ...prev, [e.target.name]: e.target.value }));
  };

  const inputClass = `w-full px-4 py-3 border rounded-xl focus:ring-2 focus:ring-primary-500 focus:border-transparent transition-all duration-300 outline-none ${
    isDark
      ? "bg-gray-700 border-gray-600 text-white placeholder-gray-400"
      : "bg-white border-gray-300 text-gray-900"
  }`;
  const labelClass = `block text-sm font-semibold ${isDark ? "text-gray-300" : "text-gray-700"} mb-2`;

  return (
    <div
      className={`min-h-[calc(100vh-5rem)] ${
        isDark
          ? "bg-gradient-to-br from-gray-900 via-gray-800 to-gray-900"
          : "bg-gradient-to-br from-gray-50 via-white to-primary-50"
      } flex items-center justify-center px-4 py-12 relative`}
    >
      <div className="absolute inset-0 overflow-hidden">
        <div className="absolute top-1/4 left-1/4 w-96 h-96 bg-gradient-to-br from-primary-200/30 to-purple-200/30 rounded-full blur-3xl"></div>
        <div className="absolute bottom-1/4 right-1/4 w-80 h-80 bg-gradient-to-tl from-blue-200/30 to-purple-200/30 rounded-full blur-3xl"></div>
      </div>

      <div className="relative z-10 w-full max-w-md">
        <div
          className={`${
            isDark
              ? "bg-gray-800/80 border-gray-700/30"
              : "bg-white/80 border-white/20"
          } backdrop-blur-lg shadow-2xl rounded-3xl p-8 border`}
        >
          <div className="text-center mb-8">
            <h1 className="text-4xl font-black bg-gradient-to-r from-primary-600 via-purple-600 to-primary-800 bg-clip-text text-transparent mb-4">
              Welcome Back
            </h1>
            <p
              className={`${isDark ? "text-gray-300" : "text-gray-600"} text-lg`}
            >
              Sign in to your JobPortal account
            </p>
          </div>

          <DemoCredentialsSection
            isLoading={isLoading}
            activeDemoType={activeDemoType}
            onQuickLogin={handleDemoLogin}
          />

          <form onSubmit={handleSubmit} className="space-y-6">
            <div>
              <label htmlFor="login-email" className={labelClass}>
                Email Address
              </label>
              <input
                id="login-email"
                type="email"
                name="email"
                autoComplete="email"
                value={formData.email}
                onChange={handleChange}
                required
                className={inputClass}
                placeholder="Enter your email"
              />
            </div>

            <div>
              <label htmlFor="login-password" className={labelClass}>
                Password
              </label>
              <input
                id="login-password"
                type="password"
                name="password"
                autoComplete="current-password"
                value={formData.password}
                onChange={handleChange}
                required
                className={inputClass}
                placeholder="Enter your password"
              />
            </div>

            {successMessage && (
              <StatusBanner
                isDark={isDark}
                type="success"
                message={successMessage}
              />
            )}
            {error && (
              <StatusBanner isDark={isDark} type="error" message={error} />
            )}

            <button
              type="submit"
              disabled={isLoading}
              className="w-full bg-gradient-to-r from-primary-600 to-purple-600 text-white font-semibold py-3 px-4 rounded-xl hover:from-primary-700 hover:to-purple-700 focus:ring-4 focus:ring-primary-300 transition-all duration-300 transform hover:scale-[1.02] disabled:opacity-50 disabled:cursor-not-allowed disabled:transform-none"
            >
              {isLoading ? "Signing In..." : "Sign In"}
            </button>

            <div className="text-center">
              <p className={isDark ? "text-gray-300" : "text-gray-600"}>
                Don&apos;t have an account?{" "}
                <Link
                  to="/register"
                  className="font-semibold text-primary-600 hover:text-primary-700 transition-colors duration-300"
                >
                  Create Account
                </Link>
              </p>
            </div>
          </form>
        </div>
      </div>
    </div>
  );
};

export default Login;
