import { useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { useAuth } from "../context/AuthContext";
import { useTheme } from "../context/ThemeContext";

const validateName = (name) => {
  const trimmed = name.trim();
  if (!trimmed) return "Name is required";
  if (trimmed.length < 5) return "Name must be at least 5 characters";
  if (trimmed.length > 30) return "Name must not exceed 30 characters";
  return "";
};

const validateEmail = (email) => {
  if (!email.trim()) return "Email is required";
  if (!/\S+@\S+\.\S+/.test(email)) {
    return "Email address must be a valid value";
  }
  return "";
};

const validatePassword = (password) => {
  if (!password) return "Password is required";
  if (password.length < 8) return "Password must be at least 8 characters";
  if (password.length > 20) return "Password must not exceed 20 characters";
  return "";
};

const validateMobile = (mobileNumber) => {
  const trimmed = mobileNumber.trim();
  if (!trimmed) return "Mobile number is required";
  if (!/^\d{10}$/.test(trimmed)) {
    return "Mobile number must be exactly 10 digits";
  }
  return "";
};

const validateRegisterForm = (formData) => {
  const newErrors = {};
  const checks = {
    name: validateName(formData.name),
    email: validateEmail(formData.email),
    password: validatePassword(formData.password),
    mobileNumber: validateMobile(formData.mobileNumber),
    confirmPassword: !formData.confirmPassword
      ? "Please confirm your password"
      : formData.password !== formData.confirmPassword
        ? "Passwords do not match"
        : "",
    company:
      formData.userType === "employer" && !formData.company.trim()
        ? "Company name is required"
        : "",
  };

  for (const [key, message] of Object.entries(checks)) {
    if (message) newErrors[key] = message;
  }
  return newErrors;
};

const RegisterField = ({
  id,
  label,
  name,
  type = "text",
  value,
  onChange,
  error,
  placeholder,
  isDark,
}) => (
  <div>
    <label
      htmlFor={id}
      className={`block text-sm font-semibold ${isDark ? "text-gray-300" : "text-gray-700"} mb-2`}
    >
      {label}
    </label>
    <input
      id={id}
      type={type}
      name={name}
      value={value}
      onChange={onChange}
      className={`w-full px-4 py-3 border rounded-xl focus:ring-2 focus:ring-primary-500 focus:border-transparent transition-all duration-300 outline-none ${
        isDark
          ? "bg-gray-700 border-gray-600 text-white placeholder-gray-400"
          : "bg-white border-gray-300 text-gray-900"
      } ${error ? "border-red-300" : "border-gray-300"}`}
      placeholder={placeholder}
    />
    {error && <p className="mt-1 text-sm text-red-600">{error}</p>}
  </div>
);

const Register = () => {
  const [formData, setFormData] = useState({
    name: "",
    email: "",
    password: "",
    confirmPassword: "",
    userType: "jobSeeker",
    mobileNumber: "",
    company: "",
  });
  const [errors, setErrors] = useState({});
  const { register, isLoading } = useAuth();
  const { theme } = useTheme();
  const navigate = useNavigate();
  const isDark = theme === "dark";

  const handleSubmit = async (e) => {
    e.preventDefault();
    setErrors({});
    const validationErrors = validateRegisterForm(formData);
    if (Object.keys(validationErrors).length > 0) {
      setErrors(validationErrors);
      return;
    }

    const result = await register(formData);
    if (result.success) {
      navigate("/login", {
        replace: true,
        state: {
          message:
            result.message ||
            "Registration successful! Please login with your credentials.",
        },
      });
      return;
    }
    setErrors(result.fieldErrors || { general: result.error });
  };

  const handleChange = (e) => {
    const { name, value } = e.target;
    setFormData((prev) => ({ ...prev, [name]: value }));
    if (errors[name]) {
      setErrors((prev) => ({ ...prev, [name]: "" }));
    }
  };

  return (
    <div
      className={`min-h-[calc(100vh-5rem)] ${
        isDark
          ? "bg-gradient-to-br from-gray-900 via-gray-800 to-gray-900"
          : "bg-gradient-to-br from-gray-50 via-white to-primary-50"
      } flex items-center justify-center px-4 py-12 relative`}
    >
      <div className="absolute inset-0 overflow-hidden">
        <div className="absolute top-1/4 right-1/4 w-96 h-96 bg-gradient-to-br from-purple-200/30 to-primary-200/30 rounded-full blur-3xl"></div>
        <div className="absolute bottom-1/4 left-1/4 w-80 h-80 bg-gradient-to-tl from-blue-200/30 to-purple-200/30 rounded-full blur-3xl"></div>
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
              Join JobPortal
            </h1>
            <p
              className={`${isDark ? "text-gray-300" : "text-gray-600"} text-lg`}
            >
              Create your account and start your journey
            </p>
          </div>

          <form onSubmit={handleSubmit} className="space-y-6">
            <RegisterField
              id="register-name"
              label="Full Name"
              name="name"
              value={formData.name}
              onChange={handleChange}
              error={errors.name}
              placeholder="Enter your full name"
              isDark={isDark}
            />
            <RegisterField
              id="register-email"
              label="Email Address"
              name="email"
              type="email"
              value={formData.email}
              onChange={handleChange}
              error={errors.email}
              placeholder="Enter your email"
              isDark={isDark}
            />
            <RegisterField
              id="register-mobile"
              label="Mobile Number"
              name="mobileNumber"
              type="tel"
              value={formData.mobileNumber}
              onChange={handleChange}
              error={errors.mobileNumber}
              placeholder="Enter 10-digit mobile number"
              isDark={isDark}
            />

            <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
              <RegisterField
                id="register-password"
                label="Password"
                name="password"
                type="password"
                value={formData.password}
                onChange={handleChange}
                error={errors.password}
                placeholder="Create password"
                isDark={isDark}
              />
              <RegisterField
                id="register-confirm-password"
                label="Confirm Password"
                name="confirmPassword"
                type="password"
                value={formData.confirmPassword}
                onChange={handleChange}
                error={errors.confirmPassword}
                placeholder="Confirm password"
                isDark={isDark}
              />
            </div>

            {errors.general && (
              <div
                className={`p-4 rounded-xl text-sm font-medium ${
                  isDark
                    ? "bg-red-900/30 border border-red-700 text-red-300"
                    : "bg-red-50 border border-red-200 text-red-700"
                }`}
              >
                {errors.general}
              </div>
            )}

            <button
              type="submit"
              disabled={isLoading}
              className="w-full bg-gradient-to-r from-primary-600 to-purple-600 text-white font-semibold py-3 px-4 rounded-xl hover:from-primary-700 hover:to-purple-700 focus:ring-4 focus:ring-primary-300 transition-all duration-300 transform hover:scale-[1.02] disabled:opacity-50 disabled:cursor-not-allowed disabled:transform-none"
            >
              {isLoading ? "Creating Account..." : "Create Account"}
            </button>

            <div className="text-center">
              <p className={isDark ? "text-gray-300" : "text-gray-600"}>
                Already have an account?{" "}
                <Link
                  to="/login"
                  className="font-semibold text-primary-600 hover:text-primary-700 transition-colors duration-300"
                >
                  Sign In
                </Link>
              </p>
            </div>
          </form>
        </div>
      </div>
    </div>
  );
};

export default Register;
