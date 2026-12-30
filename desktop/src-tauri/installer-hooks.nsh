!macro NSIS_HOOK_POSTINSTALL
  IfSilent sf_skip_vbcable
  IfFileExists "$PROGRAMFILES64\VB\CABLE\VBCABLE_ControlPanel.exe" sf_skip_vbcable
  IfFileExists "$WINDIR\System32\drivers\vbaudio_cable64_win10.sys" sf_skip_vbcable
  DetailPrint "Primeira instalacao: baixando e instalando VB-CABLE oficial (www.vb-cable.com)..."
  nsExec::ExecToLog 'powershell.exe -NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File "$INSTDIR\resources\install_vbcable.ps1"'
  sf_skip_vbcable:
!macroend
