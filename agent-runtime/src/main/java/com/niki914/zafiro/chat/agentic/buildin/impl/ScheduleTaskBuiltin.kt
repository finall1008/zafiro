package com.niki914.zafiro.chat.agentic.buildin.impl

import com.niki914.zafiro.api.util.runCatchingCancellable
import com.niki914.zafiro.chat.agentic.buildin.BuiltinTool
import com.niki914.zafiro.chat.agentic.buildin.BuiltinToolRequest
import com.niki914.zafiro.chat.agentic.buildin.BuiltinToolResult
import com.niki914.zafiro.schedule.ScheduledTask
import com.niki914.zafiro.schedule.ScheduledTaskService
import com.niki914.zafiro.service.findService
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 定时任务管理：建、查、改、删、立即执行。到点后由 app 侧用 prompt 新开一个后台会话执行，
 * 执行时没有当前对话的上下文，所以 prompt 必须自带完成任务所需的全部信息。
 */
class ScheduleTaskBuiltin : BuiltinTool() {
    override val name: String = "schedule_task"

    override val description: String =
        "Manage recurring scheduled tasks. At the scheduled time a NEW background conversation is started " +
                "with the task's prompt, without any context from the current conversation, so the prompt must be " +
                "self-contained (what to do, which skill to load). The user is notified of the run's outcome and final " +
                "reply automatically; only ask for an extra notify call if they want a specially formatted report. " +
                "Actions: create (name, prompt, time HH:mm, optional days), list, update (id + fields), " +
                "delete (id), run_now (id). days uses 1=Monday … 7=Sunday; omit or [] for every day. " +
                "Times use the device's current time zone."

    override val defaultEnabled: Boolean = true

    override val inputSchemaJson: String? get() = SCHEMA

    override suspend fun invoke(request: BuiltinToolRequest): BuiltinToolResult {
        val service = findService<ScheduledTaskService>()
            ?: return BuiltinToolResult.failure(
                code = "UNAVAILABLE",
                message = "Scheduled tasks are not available in this process.",
            )
        val obj = runCatchingCancellable { Json.parseToJsonElement(request.argumentsJson).jsonObject }
            .getOrElse {
                return BuiltinToolResult.failure(
                    code = "INVALID_ARGUMENTS_JSON",
                    message = "schedule_task arguments must be a JSON object.",
                    hint = """Example: {"action":"create","name":"米游社签到","prompt":"...","time":"08:30"}""",
                )
            }
        val action = obj.string("action")?.lowercase()
        val id = obj.string("id")
        val days = runCatchingCancellable { obj.days() }.getOrElse {
            return invalid("days", it.message ?: "days must be an array of integers 1..7.")
        }
        val time = obj.string("time")
        if (time != null && !TIME_REGEX.matches(time)) return invalid("time", "time must be 24-hour HH:mm, e.g. 08:30.")

        return when (action) {
            "create" -> {
                val name = obj.string("name")
                val prompt = obj.string("prompt")
                val errors = buildMap {
                    if (name.isNullOrBlank()) put("name", "Field 'name' is required.")
                    if (prompt.isNullOrBlank()) put("prompt", "Field 'prompt' is required.")
                    if (time == null) put("time", "Field 'time' (HH:mm) is required.")
                }
                if (errors.isNotEmpty()) {
                    return BuiltinToolResult.failure("MISSING_REQUIRED_FIELD", "create requires name, prompt and time.", fieldErrors = errors)
                }
                val task = service.create(name!!, prompt!!, time!!, days.orEmpty())
                ok("Scheduled task created.", task, service)
            }

            "list" -> BuiltinToolResult.success(
                message = "Listed scheduled tasks.",
                data = JsonObject(
                    mapOf(
                        "tasks" to JsonArray(service.list().map(::toJson)),
                        "exact_alarms_allowed" to JsonPrimitive(service.exactAlarmsAllowed()),
                    )
                ),
            )

            "update" -> {
                if (id.isNullOrBlank()) return invalid("id", "Field 'id' is required for update.")
                val task = service.update(
                    id = id,
                    name = obj.string("name"),
                    prompt = obj.string("prompt"),
                    time = time,
                    days = days,
                    enabled = obj["enabled"]?.jsonPrimitive?.booleanOrNull,
                ) ?: return notFound(id)
                ok("Scheduled task updated.", task, service)
            }

            "delete" -> {
                if (id.isNullOrBlank()) return invalid("id", "Field 'id' is required for delete.")
                if (service.delete(id)) BuiltinToolResult.success("Scheduled task deleted.") else notFound(id)
            }

            "run_now" -> {
                if (id.isNullOrBlank()) return invalid("id", "Field 'id' is required for run_now.")
                val conversationId = service.runNow(id) ?: return notFound(id)
                BuiltinToolResult.success(
                    message = "Started the task in a new background conversation.",
                    data = JsonObject(mapOf("conversation_id" to JsonPrimitive(conversationId))),
                )
            }

            else -> invalid("action", "action must be one of create, list, update, delete, run_now.")
        }
    }

    private fun ok(message: String, task: ScheduledTask, service: ScheduledTaskService): BuiltinToolResult =
        BuiltinToolResult.success(
            message = message,
            data = toJson(task),
            hint = if (service.exactAlarmsAllowed()) "" else
                "Exact alarms are not allowed on this device; the task may run a few minutes late. " +
                        "The user can allow 'Alarms & reminders' for Zafiro in system settings.",
        )

    private fun notFound(id: String) =
        BuiltinToolResult.failure("NOT_FOUND", "No scheduled task with id '$id'.", hint = "Call action=list to see ids.")

    private fun invalid(field: String, message: String) =
        BuiltinToolResult.failure("INVALID_ARGUMENT", message, fieldErrors = mapOf(field to message))

    private fun toJson(task: ScheduledTask): JsonObject = JsonObject(
        buildMap {
            put("id", JsonPrimitive(task.id))
            put("name", JsonPrimitive(task.name))
            put("prompt", JsonPrimitive(task.prompt))
            put("time", JsonPrimitive(task.time))
            put("days", JsonArray(task.days.map(::JsonPrimitive)))
            put("enabled", JsonPrimitive(task.enabled))
            task.nextRunAt?.let { put("next_run", JsonPrimitive(format(it))) }
            task.lastRunAt?.let { put("last_run", JsonPrimitive(format(it))) }
            task.lastConversationId?.let { put("last_conversation_id", JsonPrimitive(it)) }
        }
    )

    private fun format(ms: Long): String = FORMATTER.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

    private fun JsonObject.string(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)

    /** null = 未传；非法值抛 IllegalArgumentException。 */
    private fun JsonObject.days(): List<Int>? {
        val element = this["days"] ?: return null
        val values = element.jsonArray.map { item ->
            item.jsonPrimitive.intOrNull?.takeIf { it in 1..7 }
                ?: throw IllegalArgumentException("days must contain integers 1..7 (1=Monday).")
        }
        return values.distinct().sorted()
    }

    private companion object {
        private val TIME_REGEX = Regex("""^([01]\d|2[0-3]):[0-5]\d$""")
        private val FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm (EEE)")

        private val SCHEMA = """
            {
              "type": "object",
              "properties": {
                "action": {"type": "string", "enum": ["create", "list", "update", "delete", "run_now"]},
                "id": {"type": "string", "description": "Task id (update / delete / run_now)."},
                "name": {"type": "string", "description": "Short label shown as the conversation title."},
                "prompt": {"type": "string", "description": "Self-contained instructions for the background run."},
                "time": {"type": "string", "description": "24-hour HH:mm in the device time zone."},
                "days": {"type": "array", "items": {"type": "integer", "minimum": 1, "maximum": 7}, "description": "1=Monday … 7=Sunday; omit or [] for every day."},
                "enabled": {"type": "boolean", "description": "update only: pause (false) or resume (true)."}
              },
              "required": ["action"]
            }
        """.trimIndent()
    }
}
