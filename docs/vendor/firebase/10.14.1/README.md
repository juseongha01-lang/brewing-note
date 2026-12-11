# Firebase JS SDK 10.14.1 (앱에 포함한 사본)

- 출처: https://www.gstatic.com/firebasejs/10.14.1/ (firebase-app.js, firebase-auth.js, firebase-firestore.js, firebase-app-check.js)
- 라이선스: Apache License 2.0 (Copyright Google LLC). 각 파일 머리말의 라이선스 문구를 그대로 유지합니다.
- 포함한 이유: 오프라인(선박 등)에서 앱을 처음 열어도 로그인 세션 복원과 Firestore 쓰기 대기열이 준비되도록,
  그리고 짧고 느린 연결에서 SDK(약 690KB)를 다시 받지 않고 곧바로 동기화를 시작하도록 앱과 함께 배포합니다.
- 원본에서 바꾼 점 (2026-12-11):
  1. firebase-auth.js, firebase-firestore.js, firebase-app-check.js(2026-12-12 추가)의 `from"https://www.gstatic.com/firebasejs/10.14.1/firebase-app.js"`를
     `from"./firebase-app.js"`로 바꿈 (같은 폴더의 사본을 쓰도록)
  2. 세 파일 끝의 `//# sourceMappingURL=...map` 주석 제거 (지도 파일을 포함하지 않으므로)
  그 외 내용은 원본과 같습니다.
- 버전을 올릴 때: 새 버전 폴더를 만들고 위 1·2를 똑같이 적용한 뒤, index.html의 FB_URL과 sw.js의 캐시 목록을 함께 바꿉니다.
