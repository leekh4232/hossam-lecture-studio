// 강의의 md와 ipynb를 그릴 때 page.js보다 먼저 돎(WebStage.kt). 그림만 뽑으므로 앱과 잇는 다리를 붙이지 않고 빈 것을 둠
window.native = new Proxy({}, { get: () => () => {} });
