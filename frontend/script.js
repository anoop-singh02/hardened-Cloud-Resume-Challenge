// Calls the visitor-counter API and renders the result. Fails
// quietly in the UI (shows "----" rather than a broken page) since
// a stuck counter shouldn't take the whole resume down for a
// recruiter reading it.

async function loadVisitorCount() {
  const el = document.getElementById("visitor-count");
  const endpoint = window.API_ENDPOINT;

  if (!endpoint) {
    el.textContent = "n/a";
    console.warn("API_ENDPOINT not set — did config.js load?");
    return;
  }

  try {
    const response = await fetch(`${endpoint}/count`);
    if (!response.ok) throw new Error(`API returned ${response.status}`);
    const data = await response.json();
    el.textContent = String(data.count).padStart(6, "0");
  } catch (err) {
    console.error("Visitor counter failed:", err);
    el.textContent = "----";
  }
}

loadVisitorCount();
