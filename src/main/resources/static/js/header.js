document.addEventListener("DOMContentLoaded", function () {
    const path = window.location.pathname;
    const navLinks = document.querySelectorAll('.nav-link');

    navLinks.forEach(link => {
        const href = link.getAttribute('href');

        if (href && path.startsWith(href)) {
            link.classList.add('active');
        }
    });
});

// - data-confirm: 폼을 보내기 전에 확인, data-back: 이전 화면으로 이동
document.addEventListener("submit", function (e) {
    const message = e.target.dataset.confirm;
    if (message && !confirm(message)) e.preventDefault();
});
document.addEventListener("click", function (e) {
    if (e.target.closest("[data-back]")) history.back();
});

// - 서버가 준 CSRF 토큰. fetch에서는 headers에 직접 펼쳐서 사용
function csrfHeaders() {
    const meta = document.querySelector('meta[name="_csrf"]');
    return meta ? {[meta.dataset.header]: meta.content} : {};
}

// - 같은 서버로 보내는 jQuery 변경 요청에는 자동으로 추가
if (window.jQuery) {
    jQuery.ajaxPrefilter(function (options, original, xhr) {
        if (options.crossDomain || /^(GET|HEAD)$/i.test(options.type)) return;
        Object.entries(csrfHeaders()).forEach(([name, value]) => xhr.setRequestHeader(name, value));
    });
}
