# fitz AAR에는 자체 R8 규칙이 없음(1.28.5 확인). JNI가 자바 클래스와 멤버를 이름으로 찾으므로 모두 남김
-keep class com.artifex.mupdf.fitz.** { *; }
