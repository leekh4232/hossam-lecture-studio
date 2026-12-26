#!/bin/bash
# win.sh <exe>: PART의 부분을 차례로 돌림
export EXE=$(cygpath -w "$(realpath "$1")") RUN=win.py; cd "$(dirname "$0")"
go() { echo "=== $*"; python make.py 자료 > /dev/null; python win.py "$@"; }
case $PART in
play) for f in "강의 폴더 #1/lesson.json" "묶음 강의.lecture" "md 강의/lesson.json" "html 강의/lesson.json" "ipynb 강의/lesson.json" "소리 강의/lesson.json"; do go 재생.js 60 "$f"; done; go 오류.js 25 "틀린 강의/lesson.json"; go 오류.js 25 "깨진 강의/lesson.json";;
edit) go 편집.js 90 "강의 폴더 #1/lesson.json"; go 글쇠.js 60 "강의 폴더 #1/lesson.json"; go 영상.js 120 "강의 폴더 #1/lesson.json";;
press) SHOT=1 go 창누름.js 120 "강의 폴더 #1/lesson.json"; SHOT=1 go 탭누름.js 90 교안.pdf "소리 강의/lesson.json" "md 강의/lesson.json"; go 끝누름.js 120 "강의 폴더 #1/lesson.json"; go 끌기.js 40 "강의 폴더 #1/lesson.json"; go 초안누름.js 60 "초안 하나/draft.json"; SHOT=1 go 완성누름.js 120 "md 강의/lesson.json";;
finish) SHOT=1 go 완성.js 120 "강의 폴더 #1/lesson.json"
  echo "=== 저장창"; python make.py 자료 > /dev/null; attrib +R "자료\\묶음 강의.lecture"; SHOT=1 python win.py 저장창.js 90 "묶음 강의.lecture"; attrib -R "자료\\묶음 강의.lecture"
  SHOT=1 go 고침.js 100 "강의 폴더 #1/lesson.json";;
draft) go 초안.js 90 "초안 하나/draft.json"; SHOT=1 go 근거.js 40 "초안 하나/draft.json"; go 시작.js 40; SHOT=1 go 교안.js 60;;
slidev) npm i -g @slidev/cli @slidev/theme-default > /dev/null 2>&1; slidev --version; SHOT=1 go slidev.js 100 "slidev 강의/lesson.json"; go slidev초안.js 100 "slidev 초안/draft.json"; go 읽는중.js 90 "slidev 초안/draft.json";;
ai) python make.py 자료 > /dev/null; python ai.py; echo "=== 탭 끔"; python make.py 자료 > /dev/null; python ai2.py; echo "=== 한꺼번에"; python make.py 자료 > /dev/null; python multi.py;;
voice) SHOT=1 go 모델윈.js 1300 "교안.pdf"; go 말하기.js 900 "초안 하나/draft.json"; go 듣기.js 60 "초안 둘/draft.json"; go 쉼윈.js 330 "초안 하나/draft.json";;
driver) export HV_TEST_KEPT=$(cygpath -w "$PWD")\\kept HV_TEST_GOOGLE=http://127.0.0.1:18999; mkdir -p kept; echo '{"client":{"id":"i","secret":"s"},"refresh":null}' > kept/kr.hossam.lecturestudio.desktop.youtube
  python google.py 18999 kept > google.txt 2>&1 & SHOT=1 go 유튜브.js 170 "강의 폴더 #1/lesson.json"; cat google.txt; go 녹음.js 90 "초안 하나/draft.json"; go 목소리.js 60 "교안.pdf";;
esac; exit 0
