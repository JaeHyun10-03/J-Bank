/**
 * 넓은 화면의 오른쪽 여백에 두는 어드민 안내. 좁은 화면에는 여백이 없어 보이지 않는다.
 *
 * <p>가입이나 이체를 하던 중에 눌러도 입력한 내용을 잃지 않게 새 탭으로 연다.
 */
export function AdminEntry() {
  return (
    <aside
      aria-label="어드민 안내"
      className="fixed left-[calc(50%+239px)] top-1/2 hidden w-[220px] -translate-y-1/2 flex-col gap-[12px] rounded-control bg-white p-[20px] lg:flex"
    >
      <p className="break-keep text-base font-semibold text-ink">운영자 화면도 있어요</p>
      <p className="break-keep text-sm text-sub">
        고객 조회와 이상거래, 일마감을 볼 수 있어요.
      </p>
      <a
        href="/admin/login"
        target="_blank"
        rel="noopener noreferrer"
        className="flex min-h-[44px] items-center justify-center break-keep rounded-control bg-page px-[12px] text-base font-semibold text-ink transition-colors hover:bg-line"
      >
        어드민 둘러보기
        <span className="sr-only">(새 탭)</span>
      </a>
    </aside>
  );
}
