// 대여·예약 달력. 서버가 준 날짜 목록으로 월별 격자를 그리고, 고른 날짜를 대여 버튼에 넣음
document.addEventListener("DOMContentLoaded", function () {

    const root = document.getElementById("itemCalendar");
    const summary = document.getElementById("calendarSummary");
    const rentBtn = document.getElementById("rentBtn");
    if (!root || !rentBtn) return;

    const itemId = root.dataset.itemId;
    const WEEKDAYS = ["일", "월", "화", "수", "목", "금", "토"];
    const RENTAL_DAYS = 7;

    // 날짜는 UTC 기준으로만 계산해 브라우저 시간대와 무관하게 같은 날을 가리킴
    function parse(iso) {
        const [y, m, d] = iso.split("-").map(Number);
        return new Date(Date.UTC(y, m - 1, d));
    }
    function toIso(date) {
        const y = date.getUTCFullYear();
        const m = String(date.getUTCMonth() + 1).padStart(2, "0");
        const d = String(date.getUTCDate()).padStart(2, "0");
        return y + "-" + m + "-" + d;
    }
    function addDays(date, n) {
        return new Date(Date.UTC(date.getUTCFullYear(), date.getUTCMonth(), date.getUTCDate() + n));
    }
    function label(date) {
        return (date.getUTCMonth() + 1) + "월 " + date.getUTCDate() + "일";
    }

    // - mode: "book"(대여·예약) 또는 "wait"(대기 신청). 대기 신청이면 상세 화면 스크립트가 대기 폼을 제출
    function setButton(enabled, text, start, isToday, mode) {
        rentBtn.textContent = text;
        if (start) rentBtn.dataset.start = start; else delete rentBtn.dataset.start;
        if (mode) rentBtn.dataset.mode = mode; else delete rentBtn.dataset.mode;
        rentBtn.classList.toggle("disabled", !enabled);
        rentBtn.setAttribute("aria-disabled", enabled ? "false" : "true");
        rentBtn.dataset.isToday = isToday ? "true" : "false";
    }

    function addLegend(parent, swatchClass, text) {
        const item = document.createElement("span");
        item.className = "calendar-legend-item";
        const swatch = document.createElement("span");
        swatch.className = "calendar-legend-swatch " + swatchClass;
        swatch.setAttribute("aria-hidden", "true");
        item.appendChild(swatch);
        item.appendChild(document.createTextNode(text));
        parent.appendChild(item);
    }

    function render(data) {
        const today = parse(data.today);
        const last = parse(data.lastDay);
        const blocked = new Set(data.unavailable);
        // - 상품은 비었지만 이번 주 횟수를 다 쓴 날. 예약됨과 따로 표시
        const quotaFull = new Set(data.quotaFull || []);
        // - 다른 회원 예약 때문에 막힌 날 중 대기를 걸 수 있는 날, 내가 이미 대기 중인 날
        const waitable = new Set(data.waitable || []);
        const waiting = new Set(data.waiting || []);
        const buttons = [];
        let selected = null;

        // 월 단위 격자. 오늘이 속한 달부터 마지막 날이 속한 달까지
        const months = [];
        for (let cur = new Date(Date.UTC(today.getUTCFullYear(), today.getUTCMonth(), 1));
             cur <= last; cur = new Date(Date.UTC(cur.getUTCFullYear(), cur.getUTCMonth() + 1, 1))) {
            months.push(cur);
        }

        months.forEach(function (first) {
            const wrap = document.createElement("div");
            wrap.className = "calendar-month";

            const title = document.createElement("div");
            title.className = "calendar-title";
            title.textContent = first.getUTCFullYear() + "년 " + (first.getUTCMonth() + 1) + "월";
            wrap.appendChild(title);

            const grid = document.createElement("div");
            grid.className = "calendar-grid";
            WEEKDAYS.forEach(function (w) {
                const head = document.createElement("span");
                head.className = "calendar-weekday";
                head.textContent = w;
                grid.appendChild(head);
            });

            // 월 첫날 앞의 빈 칸
            for (let i = 0; i < first.getUTCDay(); i++) {
                const blank = document.createElement("span");
                blank.className = "calendar-blank";
                grid.appendChild(blank);
            }

            const daysInMonth = new Date(Date.UTC(first.getUTCFullYear(), first.getUTCMonth() + 1, 0)).getUTCDate();
            for (let day = 1; day <= daysInMonth; day++) {
                const date = new Date(Date.UTC(first.getUTCFullYear(), first.getUTCMonth(), day));
                if (date < today || date > last) {
                    const outside = document.createElement("span");
                    outside.className = "calendar-blank";
                    grid.appendChild(outside);
                    continue;
                }
                const iso = toIso(date);
                const btn = document.createElement("button");
                btn.type = "button";
                btn.className = "calendar-day";
                btn.textContent = String(day);
                btn.dataset.date = iso;
                const isBlocked = blocked.has(iso);
                const isQuotaFull = quotaFull.has(iso);
                if (waiting.has(iso)) {
                    btn.setAttribute("aria-label", label(date) + " (대기 중)");
                    btn.disabled = true;
                    btn.classList.add("waiting");
                } else if (waitable.has(iso)) {
                    btn.setAttribute("aria-label", label(date) + " (예약됨, 대기 신청 가능)");
                    btn.classList.add("waitable");
                    btn.addEventListener("click", function () { choose(date, "wait"); });
                } else if (isBlocked) {
                    btn.setAttribute("aria-label", label(date) + " (선택할 수 없음)");
                    btn.disabled = true;
                    btn.classList.add("blocked");
                } else if (isQuotaFull) {
                    btn.setAttribute("aria-label", label(date) + " (이 주 대여 횟수를 모두 사용함)");
                    btn.disabled = true;
                    btn.classList.add("quota-full");
                } else {
                    btn.setAttribute("aria-label", label(date) + " (선택 가능)");
                    // - 처음 선택되는 날은 대여·예약 가능한 첫 날
                    if (!selected) selected = date;
                    btn.addEventListener("click", function () { choose(date, "book"); });
                }
                buttons.push(btn);
                grid.appendChild(btn);
            }

            wrap.appendChild(grid);
            root.appendChild(wrap);
        });

        // 달력 아래 범례. 횟수 소진·대기 항목은 해당하는 날이 있을 때만
        const legend = document.createElement("div");
        legend.className = "calendar-legend";
        addLegend(legend, "legend-available", "선택 가능");
        addLegend(legend, "legend-blocked", "예약됨");
        if (quotaFull.size > 0) addLegend(legend, "legend-quota-full", "횟수 소진");
        if (waitable.size > 0) addLegend(legend, "legend-waitable", "대기 가능");
        if (waiting.size > 0) addLegend(legend, "legend-waiting", "대기 중");
        root.insertAdjacentElement("afterend", legend);

        // 고른 날짜 표시와 대여 버튼 갱신
        function choose(date, mode) {
            const iso = toIso(date);
            buttons.forEach(function (b) { b.classList.toggle("selected", b.dataset.date === iso); });
            const end = addDays(date, RENTAL_DAYS);
            const isToday = iso === data.today;
            if (mode === "wait") {
                summary.textContent = label(date) + " 시작 · " + label(end) + " 반납 예정 (대기 신청)";
                setButton(true, "대기 신청", iso, false, "wait");
            } else {
                summary.textContent = label(date) + " 시작 · " + label(end) + " 반납 예정";
                setButton(true, isToday ? "대여하기" : "예약하기", iso, isToday, "book");
            }
        }

        if (selected) {
            choose(selected, "book");
        } else if (waitable.size > 0) {
            summary.textContent = "예약할 수 있는 날짜가 없습니다. 찬 날짜를 골라 대기를 신청할 수 있습니다.";
            setButton(false, "날짜를 선택해 주세요", null, false, null);
        } else {
            summary.textContent = "선택할 수 있는 날짜가 없습니다.";
            setButton(false, "날짜를 선택해 주세요", null, false, null);
        }
    }

    fetch("/item/calendar/" + encodeURIComponent(itemId), {
        method: "GET",
        credentials: "same-origin",
        headers: { "Accept": "application/json" }
    })
        .then(function (res) {
            if (!res.ok) throw new Error("calendar " + res.status);
            return res.json();
        })
        .then(render)
        .catch(function () {
            summary.textContent = "달력을 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.";
            setButton(false, "날짜를 선택해 주세요", null, false, null);
        });
});
