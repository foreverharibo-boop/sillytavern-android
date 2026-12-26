package dev.silly.flight
import android.app.Activity
import android.os.Looper
import android.view.MotionEvent
import android.webkit.ValueCallback
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[30])
class ScrollWorkTest {
 @Test fun swipesCancelAndHiddenImeNeverScheduleKeyboardJavascript() {
  val controller=Robolectric.buildActivity(Activity::class.java).setup();val activity=controller.get()
  val scripts=mutableListOf<String>()
  val web=object:SessionWebView(activity){
   override fun evaluateJavascript(script:String,callback:ValueCallback<String>?){scripts.add(script)}
  }
  activity.setContentView(web);web.keyboardGuardReady=true
  fun event(action:Int,x:Float,y:Float){val e=MotionEvent.obtain(100,150,action,x,y,0);web.dispatchTouchEvent(e);e.recycle()}
  try{
   repeat(50){event(MotionEvent.ACTION_DOWN,20f,300f);event(MotionEvent.ACTION_MOVE,20f,30f);event(MotionEvent.ACTION_UP,20f,30f);shadowOf(Looper.getMainLooper()).idle()}
   shadowOf(Looper.getMainLooper()).idle();assertEquals(0,scripts.size)
   event(MotionEvent.ACTION_DOWN,20f,20f);event(MotionEvent.ACTION_CANCEL,20f,20f)
   shadowOf(Looper.getMainLooper()).idle();assertEquals(0,scripts.size)
   web.imeVisible=false;event(MotionEvent.ACTION_DOWN,20f,20f);event(MotionEvent.ACTION_UP,20f,20f)
   shadowOf(Looper.getMainLooper()).idle();assertEquals(0,scripts.size)
   web.imeVisible=true;event(MotionEvent.ACTION_DOWN,20f,20f);event(MotionEvent.ACTION_UP,20f,20f)
   shadowOf(Looper.getMainLooper()).idle();assertEquals(1,scripts.size)
   assertTrue(scripts.single().contains("shouldDismissKeyboard"))
  }finally{web.destroy();controller.pause().stop().destroy()}
 }
}
