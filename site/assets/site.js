/* 续看 · 展示站脚本：只做一件事——复制规则地址。
   没有滚动监听、没有 IntersectionObserver、没有粘性栏切换，
   页面渲染全程静态，不会出现闪屏。 */
(() => {
  'use strict';

  document.querySelectorAll('.copy').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const source = document.querySelector(btn.dataset.copy);
      if (!source) return;
      const text = source.textContent.trim();

      try {
        await navigator.clipboard.writeText(text);
      } catch {
        const tmp = document.createElement('textarea');
        tmp.value = text;
        tmp.setAttribute('readonly', '');
        tmp.style.position = 'fixed';
        tmp.style.top = '-1000px';
        document.body.appendChild(tmp);
        tmp.select();
        document.execCommand('copy');
        tmp.remove();
      }

      const original = btn.textContent;
      btn.textContent = '已复制';
      btn.classList.add('is-done');
      setTimeout(() => {
        btn.textContent = original;
        btn.classList.remove('is-done');
      }, 1500);
    });
  });
})();
