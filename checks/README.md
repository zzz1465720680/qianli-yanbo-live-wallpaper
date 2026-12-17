# 竖屏回归检查

在项目根目录运行。以下示例使用本地 JDK 17 与 Gradle 9.x，检查编译出来的 Kotlin 类，无需连接手机：

```powershell
$env:JAVA_HOME = '<JDK_17_PATH>'
$gradle = '<GRADLE_9_PATH>'
& "$gradle\bin\gradle.bat" :app:assembleDebug
$classes = 'app\build\intermediates\built_in_kotlinc\debug\compileDebugKotlin\classes'
$stdlib = Join-Path $gradle 'lib\kotlin-stdlib-2.2.0.jar'
& "$env:JAVA_HOME\bin\java.exe" -cp "$classes;$stdlib" checks\PortraitCheck.java
& "$env:JAVA_HOME\bin\java.exe" "-Dfile.encoding=UTF-8" -cp "$classes;$stdlib" checks\NightCheck.java
```

检查包括四种屏幕比例、手指拖动与轻甩、边界收停、锁屏首帧、解锁回到两页、触点到画卷坐标的换算和昼夜色调。若更换画卷，需按新图中船篷、松树、亭子和远塔的位置重新测量取景范围。

实机检查时，首页的船应当位于分页圆点左侧，次页的桥应当出现在圆点右侧。慢划和快划各往返一次，并对照圆点是否选中正确页面。系统分发的手势事件、锁屏样式和桌面布局需要另行在设备上确认。

## 天气与界面

常规构建执行 `gradle :app:testDebugUnitTest`；独立试色执行 `gradle -Pandroid.onlyEnableUnitTestForTheTestedBuildType=false :app:testProofUnitTest`。测试用合成天气与模拟 Android 环境，不安装或设置手机壁纸。只在首次下载编译和测试依赖时需要联网。

## 夜泊（独立试色版不含定时或锁屏功能）

NightCheck 检查默认明度、睡前过渡、每日 1440 分钟的题词和提醒边界、跨日及夏令时排程。它不会向手机发送命令。

在手机上测试时，先确认已知原有的锁屏密码或图案，保存手头的内容。在「夜泊」中点「试锁一次」，确认后切到其他应用。20 秒后应进入系统锁屏，重新亮屏仍需解锁。此操作使用独立的一次性定时任务，不改手机时间、每日定时或系统应用限制。

系统应用限制独立验证。在「健康使用手机 → 设备使用限制」给当前日期类别添加一个即将开始的短时段。在时段内检查普通应用、拨号和时钟，到期后再次检查相同的应用。退出设置页使更改生效，用完只删除临时条目。正式设置为两类日期均 00:00–06:30，全天额度设到上限。不要在手机上修改系统时间来模拟跨日。

「天象 → 自由试景」会改变画面和小组件。夜泊锁屏只读取手机的本地真实时间，恢复「实时天气」即可退出试景。
