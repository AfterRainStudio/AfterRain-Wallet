package app.afterrain.wallet

import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT

fun MainActivity.farewell(){
    sheet("卸载前备份",content={dialog->
        put(text("ฅ( •́ ω •̀ )ฅ",28,fg,true).apply{gravity=Gravity.CENTER},dp(57))
        put(text("真的要和我说再见啦？🥺",19,fg,true).apply{gravity=Gravity.CENTER},dp(42))
        put(text("小爪爪松开前，先把小账本带走吧～ 🐾\n卸载后，本机的卡片、流水和定存记录都会被清除。",16,fg).apply{setLineSpacing(dp(4).toFloat(),1f)},WRAP_CONTENT,9)
        put(label("📦 备份文件未加密，请妥善保管。"))
        put(action("先备份小账本",android.graphics.Color.WHITE){
            dialog.dismiss()
            export("卡包备份.json",pack(ordered()))
        }.apply{background=rounded(0xff007aff.toInt(),24)},dp(50),16)
        put(action("再陪你一会儿 🐱"){dialog.cancel()})
    })
}
