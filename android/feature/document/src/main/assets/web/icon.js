// 강의의 html에서 stage.js보다 먼저 돎(WebStage.kt). 탭의 아이콘은 화면에 나오지 않고 맥의 PC판은 부르지도 않으므로,
// Slidev가 덱마다 넣는 인터넷의 아이콘을 stage.js가 경고로 모으지 않게 함
addEventListener(
  'securitypolicyviolation',
  (event) => {
    if ([...document.querySelectorAll('link[rel~=icon]')].some((link) => link.href === event.blockedURI)) event.stopImmediatePropagation();
  },
  true,
);
