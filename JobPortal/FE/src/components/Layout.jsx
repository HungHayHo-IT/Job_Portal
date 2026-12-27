import { useSyncExternalStore } from "react";
import { Outlet } from "react-router-dom";
import { Loader2 } from "lucide-react";
import { getColdStartState, subscribeColdStart } from "../config/httpClient";
import Navbar from "./Navbar";
import Footer from "./Footer";

const ColdStartBanner = () => {
  const isColdStart = useSyncExternalStore(
    subscribeColdStart,
    getColdStartState
  );
  if (!isColdStart) {
    return null;
  }
  return (
    <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 pt-3">
      <div
        role="status"
        aria-live="polite"
        className="flex items-center gap-2.5 rounded-xl border border-amber-200 bg-amber-50 px-4 py-2.5 text-sm font-medium text-amber-900 dark:border-amber-800 dark:bg-amber-900/30 dark:text-amber-200"
      >
        <Loader2 className="h-4 w-4 shrink-0 animate-spin" aria-hidden="true" />
        <span>
          Demo server is waking up (~30–60s on free tier). Thanks for waiting...
        </span>
      </div>
    </div>
  );
};

const Layout = () => {
  return (
    <div className="min-h-screen bg-white dark:bg-gray-900 transition-colors">
      <Navbar />
      <ColdStartBanner />
      <main>
        <Outlet />
      </main>
      <Footer />
    </div>
  );
};

export default Layout;
