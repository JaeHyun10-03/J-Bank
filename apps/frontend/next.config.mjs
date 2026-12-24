/** @type {import('next').NextConfig} */
const nextConfig = {
  // 동작하지 않아 없앤 화면의 주소. 저장해 둔 주소로 들어와도 404 대신 가까운 화면을 보인다.
  // 브라우저가 영구히 기억하지 않도록 임시 이동(307)으로 둔다.
  async redirects() {
    return [
      { source: "/benefits", destination: "/", permanent: false },
      { source: "/services", destination: "/", permanent: false },
      { source: "/menu/settings", destination: "/menu", permanent: false },
    ];
  },
};

export default nextConfig;
