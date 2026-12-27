package local.httpfx;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;

final class NativeCaption {
  interface User32 extends StdCallLibrary {
    Pointer GetActiveWindow();
  }

  interface Dwm extends StdCallLibrary {
    int DwmSetWindowAttribute(Pointer window, int key, IntByReference value, int size);
  }

  static void apply() {
    if (!System.getProperty("os.name").startsWith("Windows")) return;
    try {
      // GetActiveWindow is local to the JavaFX application thread.
      Pointer hwnd = Native.load("user32", User32.class).GetActiveWindow();
      if (hwnd == null) return;
      var dwm = Native.load("dwmapi", Dwm.class);
      dwm.DwmSetWindowAttribute(hwnd, 20, new IntByReference(1), 4);
      // Windows COLORREF stores RGB as 0x00BBGGRR.
      dwm.DwmSetWindowAttribute(hwnd, 35, new IntByReference(0x2c211b), 4);
      dwm.DwmSetWindowAttribute(hwnd, 36, new IntByReference(0xfcf3ed), 4);
    } catch (LinkageError | RuntimeException ignored) {
      // Native decoration is optional; keep the system default if unavailable.
    }
  }
}
