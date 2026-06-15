import { NotificationScheduleItem } from "../api/debts";

export function NotificationCalendar({ schedule }: { schedule: NotificationScheduleItem[] }) {
  const scheduledByDate = new Map(schedule.map((item) => [item.scheduledDate, item]));
  const months = buildCalendarMonths(schedule);

  return (
    <div className="calendar-months">
      {months.map((month) => (
        <section
          key={`${month.year}-${month.month}`}
          className="calendar-month"
          aria-label={formatMonthTitle(month.year, month.month)}
        >
          <h3>{formatMonthTitle(month.year, month.month)}</h3>
          <div className="calendar-weekdays" aria-hidden="true">
            {["L", "M", "X", "J", "V", "S", "D"].map((weekday) => (
              <span key={weekday}>{weekday}</span>
            ))}
          </div>
          <div className="calendar-grid">
            {month.days.map((day, index) => {
              if (!day) {
                return <span key={`empty-${index}`} className="calendar-day empty" aria-hidden="true" />;
              }

              const scheduleItem = scheduledByDate.get(day.isoDate);
              const label = scheduleItem
                ? `${formatScheduleDate(day.isoDate)}: ${scheduleItem.channels
                    .map(formatChannel)
                    .join(" + ")}. ${formatTimelineStatus(scheduleItem.timelineStatus)}.`
                : formatScheduleDate(day.isoDate);

              return (
                <span
                  key={day.isoDate}
                  className={`calendar-day ${scheduleItem ? scheduleItem.timelineStatus.toLowerCase() : ""}`}
                  aria-label={label}
                >
                  {day.dayNumber}
                </span>
              );
            })}
          </div>
        </section>
      ))}

      <div className="calendar-summary" aria-label="Resumen de reclamaciones programadas">
        {schedule.map((item) => (
          <span key={`${item.sequenceNumber}-${item.scheduledDate}`} className={item.timelineStatus.toLowerCase()}>
            {formatShortScheduleDate(item.scheduledDate)} · {item.channels.map(formatChannel).join(" + ")} ·{" "}
            {formatTimelineStatus(item.timelineStatus)}
          </span>
        ))}
      </div>
    </div>
  );
}

function buildCalendarMonths(schedule: NotificationScheduleItem[]) {
  const monthKeys = Array.from(new Set(schedule.map((item) => item.scheduledDate.slice(0, 7)))).sort();

  return monthKeys.map((monthKey) => {
    const [year, month] = monthKey.split("-").map(Number);
    const firstDay = new Date(year, month - 1, 1);
    const daysInMonth = new Date(year, month, 0).getDate();
    const leadingEmptyDays = (firstDay.getDay() + 6) % 7;
    const days: Array<{ dayNumber: number; isoDate: string } | null> = Array.from(
      { length: leadingEmptyDays },
      () => null,
    );

    for (let dayNumber = 1; dayNumber <= daysInMonth; dayNumber++) {
      days.push({
        dayNumber,
        isoDate: `${year}-${String(month).padStart(2, "0")}-${String(dayNumber).padStart(2, "0")}`,
      });
    }

    return { year, month, days };
  });
}

function formatMonthTitle(year: number, month: number) {
  return new Intl.DateTimeFormat("es-ES", {
    month: "long",
    year: "numeric",
  }).format(new Date(year, month - 1, 1));
}

function formatScheduleDate(value: string) {
  return new Intl.DateTimeFormat("es-ES", {
    day: "2-digit",
    month: "long",
    year: "numeric",
  }).format(new Date(`${value}T00:00:00`));
}

function formatShortScheduleDate(value: string) {
  return new Intl.DateTimeFormat("es-ES", {
    day: "2-digit",
    month: "short",
  }).format(new Date(`${value}T00:00:00`));
}

function formatChannel(channel: string) {
  const labels: Record<string, string> = {
    EMAIL: "Correo electrónico",
    SMS: "Mensaje móvil",
  };

  return labels[channel] ?? channel;
}

function formatTimelineStatus(status: string) {
  const labels: Record<string, string> = {
    COMPLETED: "Aviso realizado",
    PENDING: "Pendiente",
  };

  return labels[status] ?? status;
}
