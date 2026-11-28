package ru.moyspisok.app;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.os.Build;
import android.app.AlarmManager;
import java.util.Calendar;
import androidx.core.app.NotificationCompat;
public class ReminderReceiver extends BroadcastReceiver {
 @Override public void onReceive(Context context, Intent intent) {
  String title=intent.getStringExtra("title"); if(title==null||title.trim().isEmpty()) title="Напоминание";
  Intent launch=context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
  PendingIntent pi=PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
  NotificationCompat.Builder b=new NotificationCompat.Builder(context,"moy_notes_reminders").setSmallIcon(R.drawable.ic_app).setContentTitle(title).setContentText("Пора вернуться к вашей заметке").setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).setContentIntent(pi);
  NotificationManager nm=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE); if(nm!=null)nm.notify(intent.getStringExtra("noteId")==null?1:intent.getStringExtra("noteId").hashCode(),b.build());
  String repeat=intent.getStringExtra("repeat");
  if(repeat!=null && !"none".equals(repeat)) {
   Calendar next=Calendar.getInstance();
   if("daily".equals(repeat)) next.add(Calendar.DAY_OF_YEAR,1);
   else if("weekly".equals(repeat)) next.add(Calendar.WEEK_OF_YEAR,1);
   else if("monthly".equals(repeat)) next.add(Calendar.MONTH,1);
   Intent again=new Intent(context,ReminderReceiver.class); again.putExtra("title",title); again.putExtra("noteId",intent.getStringExtra("noteId")); again.putExtra("repeat",repeat);
   int req=intent.getStringExtra("noteId")==null?1:intent.getStringExtra("noteId").hashCode();
   PendingIntent alarm=PendingIntent.getBroadcast(context,req,again,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
   AlarmManager am=(AlarmManager)context.getSystemService(Context.ALARM_SERVICE); if(am!=null)am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,next.getTimeInMillis(),alarm);
  }
 }
}