package app.afterrain.wallet

import android.graphics.Color
import android.graphics.Typeface
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.inputmethod.InputMethodManager
import android.widget.*
import kotlin.math.max

// Pieces shared by the three form pages.

fun EditText.onText(fn:(String)->Unit){
    addTextChangedListener(object:TextWatcher{
        override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
        override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){}
        override fun afterTextChanged(s:Editable?){fn(s?.toString()?:"")}
    })
}

// A keystroke that would break the number format is simply not taken.
fun EditText.limit(decimals:Int,whole:Int){
    filters=arrayOf(InputFilter{source,start,end,dest,dstart,dend->
        val next=dest.substring(0,dstart)+source.substring(start,end)+dest.substring(dend)
        if(fits(next,decimals,whole))null else dest.subSequence(dstart,dend)
    })
}

// An input that sits inside a row or on the page, without its own box.
fun MainActivity.plain(hint:String,value:String):EditText=input(hint,value).apply{
    background=null;gravity=Gravity.END or Gravity.CENTER_VERTICAL;setPadding(dp(8),0,0,0)
}

fun MainActivity.bigAmount(value:String):EditText=input("0",value).apply{
    inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
    limit(2,10)
    setHintTextColor(fg);background=null;setPadding(0,0,0,0);gravity=Gravity.CENTER_VERTICAL
    typeface=Typeface.DEFAULT_BOLD;letterSpacing=-.02f;minWidth=dp(30);maxWidth=dp(275)
    contentDescription="金额";setSelection(length())
    // Long amounts step down in size so that every digit stays in view.
    fun size(n:Int){textSize=if(n<=8)43f else if(n<=11)34f else 28f}
    size(length())
    onText{size(it.length)}
}

fun MainActivity.amountRow(amount:EditText)=row().apply{
    gravity=Gravity.CENTER
    put(text("¥ ",25,fg,true));put(amount,dp(62))
    setOnClickListener{
        amount.requestFocus()
        context.getSystemService(InputMethodManager::class.java).showSoftInput(amount,InputMethodManager.SHOW_IMPLICIT)
    }
}

fun MainActivity.tileColumn(color:Int)=column().apply{background=rounded(color,14);clipToOutline=true}

fun MainActivity.formRow(label:String,value:View,height:Int=50)=row().apply{
    setPadding(dp(16),0,dp(14),0)
    put(text(label,16,fg))
    put(value,dp(height),0,1f)
}

fun MainActivity.hairline(group:LinearLayout){
    group.addView(View(this).apply{setBackgroundColor(if(dark)0x1fffffff else 0x1a000000)},
        LinearLayout.LayoutParams(MATCH_PARENT,max(1,dp(1)/2)).apply{leftMargin=dp(16)})
}

// The card the form belongs to, drawn small.
fun MainActivity.cardFace(card:Card,radius:Int=10,named:Boolean=true)=FrameLayout(this).apply{
    background=rounded(0xff253652.toInt(),radius);clipToOutline=true
    val art=ImageView(context).apply{scaleType=ImageView.ScaleType.CENTER_CROP}
    image(card.src,art);addView(art)
    if(named&&!card.printed)addView(text(card.name,12,Color.WHITE,true).apply{
        setPadding(dp(9),dp(9),dp(9),0);gravity=Gravity.TOP;maxLines=1;ellipsize=TextUtils.TruncateAt.END
        setShadowLayer(4f,0f,1f,Color.BLACK)
    })
}

// Both amount forms use one layout, including when editing a saved record.
fun LinearLayout.amountHeader(host:MainActivity,face:View,amount:EditText,caption:TextView){
    val column=this
    with(host){
        val width=dp(196).coerceAtMost((resources.displayMetrics.widthPixels-dp(48)).coerceAtLeast(dp(80)))
        face.tag="amount-preview"
        column.addView(face,LinearLayout.LayoutParams(width,(width*816f/1296f+.5f).toInt()).apply{
            gravity=Gravity.CENTER_HORIZONTAL;topMargin=dp(10)
        })
        column.put(amountRow(amount),dp(75),10)
        column.put(caption,dp(24))
    }
}
