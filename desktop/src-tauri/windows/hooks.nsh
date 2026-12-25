; PDF, md, ipynb and html files get Hossam Lecture Studio in their "Open with" list only, which leaves
; the default program as it is (DESIGN.md, the owner's decision of
; 2026-12-19). Tauri's own file associations set the default value of
; Software\Classes\.pdf to the app (FileAssociation.nsh, APP_ASSOCIATE), so
; Windows registers its file type here instead (tauri.windows.conf.json).

!define HV_PDF_CLASS "HossamLectureStudio.pdf"
!define HV_MD_CLASS "HossamLectureStudio.md"
!define HV_IPYNB_CLASS "HossamLectureStudio.ipynb"
!define HV_HTML_CLASS "HossamLectureStudio.html"

; A file type of the app, `class` named `name`, in the "Open with" list of `ext`.
!macro HV_OPEN_WITH ext class name
  WriteRegStr SHCTX "Software\Classes\${class}" "" "${name}"
  WriteRegStr SHCTX "Software\Classes\${class}\DefaultIcon" "" "$\"$INSTDIR\${MAINBINARYNAME}.exe$\",0"
  WriteRegStr SHCTX "Software\Classes\${class}\shell\open\command" "" "$\"$INSTDIR\${MAINBINARYNAME}.exe$\" $\"%1$\""
  WriteRegStr SHCTX "Software\Classes\${ext}\OpenWithProgids" "${class}" ""
!macroend

!macro HV_NOT_OPEN_WITH ext class
  DeleteRegValue SHCTX "Software\Classes\${ext}\OpenWithProgids" "${class}"
  DeleteRegKey SHCTX "Software\Classes\${class}"
!macroend

!include WinVer.nsh

; Windows 11 (build 22000) or later only (the owner's decision of 2026-12-20).
; A silent install (/S, as the updater may run it) writes to the console
; instead of a box, as Tauri's installer does when it refuses a downgrade.
!define HV_WIN11_ONLY "Hossam Lecture Studio는 Windows 11 이상에서만 설치할 수 있습니다."

!macro NSIS_HOOK_PREINSTALL
  ${IfNot} ${AtLeastBuild} 22000
    ${If} ${Silent}
      !insertmacro WriteErrorToConsole "${HV_WIN11_ONLY}"
    ${Else}
      MessageBox MB_ICONSTOP "${HV_WIN11_ONLY}$\n이 컴퓨터에는 설치하지 않고 끝냅니다."
    ${EndIf}
    Abort
  ${EndIf}
!macroend

!macro NSIS_HOOK_POSTINSTALL
  !insertmacro HV_OPEN_WITH ".pdf" "${HV_PDF_CLASS}" "PDF"
  !insertmacro HV_OPEN_WITH ".md" "${HV_MD_CLASS}" "Markdown"
  !insertmacro HV_OPEN_WITH ".ipynb" "${HV_IPYNB_CLASS}" "Jupyter Notebook"
  !insertmacro HV_OPEN_WITH ".html" "${HV_HTML_CLASS}" "HTML"
  !insertmacro HV_OPEN_WITH ".htm" "${HV_HTML_CLASS}" "HTML"
  System::Call "shell32::SHChangeNotify(i 0x08000000, i 0x1000, p 0, p 0)"
!macroend

!macro NSIS_HOOK_POSTUNINSTALL
  !insertmacro HV_NOT_OPEN_WITH ".pdf" "${HV_PDF_CLASS}"
  !insertmacro HV_NOT_OPEN_WITH ".md" "${HV_MD_CLASS}"
  !insertmacro HV_NOT_OPEN_WITH ".ipynb" "${HV_IPYNB_CLASS}"
  !insertmacro HV_NOT_OPEN_WITH ".html" "${HV_HTML_CLASS}"
  !insertmacro HV_NOT_OPEN_WITH ".htm" "${HV_HTML_CLASS}"
  System::Call "shell32::SHChangeNotify(i 0x08000000, i 0x1000, p 0, p 0)"
!macroend
