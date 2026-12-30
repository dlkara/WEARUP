// - 바닥까지 스크롤하면 다음 페이지를 서버에서 받아 목록 뒤에 붙임
// - 스크립트가 실행되지 않거나 실패하면 '더 보기' 링크로 이동
document.addEventListener('DOMContentLoaded', function () {
    const rows = document.querySelector('[data-page-rows]');
    let loading = false;

    async function loadNext() {
        const link = document.querySelector('[data-next-page]');
        if (!link || loading) return;
        loading = true;
        try {
            const response = await fetch(link.href);
            if (!response.ok) throw new Error('HTTP ' + response.status);
            const page = new DOMParser().parseFromString(await response.text(), 'text/html');
            rows.append(...page.querySelector('[data-page-rows]').children);
            const next = page.querySelector('[data-next-page]');
            if (next) link.href = next.getAttribute('href');
            else link.parentElement.remove();
            loading = false;
        } catch (e) {
            // - loading을 풀지 않아 스크롤할 때마다 다시 요청하지 않음
            console.error(e);
        }
    }

    window.addEventListener('scroll', () => {
        if (window.innerHeight + window.scrollY >= document.body.offsetHeight - 50) loadNext();
    });
});
