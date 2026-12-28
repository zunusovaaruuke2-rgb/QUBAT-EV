package kg.qubat.ev

import android.graphics.*

internal fun connectorMarker(station:Station,selected:Boolean):Bitmap =
    stationMarker(station,if(selected)1f else 0f)
internal fun stationMarker(station:Station,selected:Boolean):Bitmap=connectorMarker(station,selected)
internal fun stationMarker(station:Station,progress:Float):Bitmap=renderConnectorMarker(markerStates(station),progress,station.mapLabel)

/** Fixed original bitmap/footprint. Only its contents scale, so the SDK anchor never jumps. */
internal fun renderConnectorMarker(states:List<MarkerAvailability>,selectionProgress:Float=0f,label:String?=null):Bitmap {
    val progress=selectionProgress.coerceIn(0f,1f)
    val bitmap=Bitmap.createBitmap(MARKER_BITMAP_SIZE,MARKER_BITMAP_SIZE,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(bitmap)
    canvas.scale(MARKER_BITMAP_SIZE/112f,MARKER_BITMAP_SIZE/112f)
    canvas.scale(markerScale(progress),markerScale(progress),56f,51f)
    val unknown = label != null && states.all { it == MarkerAvailability.UNKNOWN }
    if (unknown) canvas.scale(.82f, .82f, 56f, 51f)
    val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    // Concentric translucent shadows avoid bitmap blur/filter allocations during animation.
    paint.color=0x09000000;canvas.drawCircle(56f,56f,51f,paint)
    paint.color=0x12000000;canvas.drawCircle(56f,55.5f,49.5f,paint)
    paint.color=0x1D000000;canvas.drawCircle(56f,55f,48f,paint)
    paint.shader=LinearGradient(0f,3f,0f,99f,0xFF446661.toInt(),0xFF102D2A.toInt(),Shader.TileMode.CLAMP)
    canvas.drawCircle(56f,51f,48f,paint)
    paint.shader=null
    paint.color=0xFF173B37.toInt();canvas.drawCircle(56f,51f,46.5f,paint)
    val ring=RectF(17.5f,12.5f,94.5f,89.5f)
    paint.style=Paint.Style.STROKE;paint.strokeWidth=13f;paint.strokeCap=Paint.Cap.BUTT
    val segments=if(unknown) emptyList() else markerSegments(states)
    if (unknown) {
        paint.color=MarkerAvailability.UNKNOWN.argb
        paint.strokeWidth=3f
        canvas.drawCircle(56f,51f,43f,paint)
    }
    segments.forEach{segment->
        paint.color=segment.color
        canvas.drawArc(ring,segment.start,segment.sweep,false,paint)
    }
    // A thin highlight gives depth while the middle of each segment retains its exact status colour.
    paint.strokeWidth=.8f;paint.color=0x36FFFFFF
    val highlight=RectF(11.5f,6.5f,100.5f,95.5f)
    segments.forEach{segment->canvas.drawArc(highlight,segment.start,segment.sweep,false,paint)}
    paint.style=Paint.Style.FILL
    paint.color=if(label==null) 0xFF173B37.toInt() else 0xFFFFF4E2.toInt()
    canvas.drawCircle(56f,51f,if(unknown) 37f else 31f,paint)
    val numberAlpha=if(label!=null) 255 else ((1f-progress*2f).coerceIn(0f,1f)*255).toInt()
    if(numberAlpha>0) {
        paint.color=if(label==null) Color.WHITE else 0xFF16363A.toInt();paint.alpha=numberAlpha
        paint.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        paint.textAlign=Paint.Align.CENTER
        val number=label ?: states.size.toString()
        paint.textSize=if(number.length==1)36f else if(number.length==2)32f else 26f
        val width=paint.measureText(number)
        if(width>52f)paint.textSize*=52f/width
        canvas.drawText(number,56f,51f-(paint.ascent()+paint.descent())/2,paint)
    }
    if (unknown) {
        paint.color=MarkerAvailability.UNKNOWN.argb
        canvas.drawCircle(23f,19f,13f,paint)
        paint.color=0xFF122D45.toInt()
        paint.textSize=20f
        canvas.drawText("?",23f,19f-(paint.ascent()+paint.descent())/2,paint)
    }
    val checkAlpha=if(label!=null) 0 else ((progress*2f-1f).coerceIn(0f,1f)*255).toInt()
    if(label!=null && states.isNotEmpty()) {
        paint.color=0xFF0D2725.toInt()
        canvas.drawRoundRect(65f,73f,108f,104f,10f,10f,paint)
        paint.color=Color.WHITE
        paint.textSize=23f
        val count=states.size.toString()
        canvas.drawText(count,86.5f,88.5f-(paint.ascent()+paint.descent())/2,paint)
    }
    if(checkAlpha>0) {
        paint.color=Color.WHITE;paint.alpha=checkAlpha
        paint.style=Paint.Style.STROKE;paint.strokeWidth=7f
        paint.strokeCap=Paint.Cap.ROUND;paint.strokeJoin=Paint.Join.ROUND
        canvas.drawPath(Path().apply{moveTo(37f,51f);lineTo(50f,64f);lineTo(76f,37f)},paint)
    }
    return bitmap
}
