package com.lucky.multilock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun CalculatorDisguiseScreen(
    onUnlockTriggered: () -> Unit
) {
    var display by remember { mutableStateOf("0") }
    var expression by remember { mutableStateOf("") }

    fun onCalcButton(label: String) {
        when (label) {
            "C" -> {
                display = "0"
                expression = ""
            }
            "=" -> {
                if (display == "1234" || display == "0000") {
                    onUnlockTriggered()
                    return
                }
                try {
                    val result = evaluateSimpleExpr(expression + display)
                    display = result
                    expression = ""
                } catch (e: Exception) {
                    display = "Error"
                }
            }
            "+", "-", "×", "÷" -> {
                expression = "$display $label "
                display = "0"
            }
            "±" -> {
                if (display != "0" && display != "Error") {
                    display = if (display.startsWith("-")) display.substring(1) else "-$display"
                }
            }
            "%" -> {
                val valNum = display.toDoubleOrNull() ?: 0.0
                display = (valNum / 100.0).toString()
            }
            else -> {
                display = if (display == "0" || display == "Error") label else display + label
            }
        }
    }

    val buttons = listOf(
        listOf("C", "±", "%", "÷"),
        listOf("7", "8", "9", "×"),
        listOf("4", "5", "6", "-"),
        listOf("1", "2", "3", "+"),
        listOf("0", ".", "=")
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(16.dp)
    ) {
        Spacer(modifier = Modifier.weight(1f))

        Text(
            text = expression,
            color = Color.Gray,
            fontSize = 20.sp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            textAlign = TextAlign.End
        )
        Text(
            text = display,
            color = Color.White,
            fontSize = 48.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            textAlign = TextAlign.End,
            maxLines = 1
        )

        Spacer(modifier = Modifier.height(16.dp))

        for (row in buttons) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (btn in row) {
                    val isOp = btn in listOf("÷", "×", "-", "+", "=")
                    val isAction = btn in listOf("C", "±", "%")
                    val bgColor = when {
                        isOp -> Color(0xFFFF9500)
                        isAction -> Color(0xFFA5A5A5)
                        else -> Color(0xFF333333)
                    }
                    val textColor = if (isAction) Color.Black else Color.White

                    val weight = if (btn == "0" && row.size == 3) 2f else 1f

                    Button(
                        onClick = { onCalcButton(btn) },
                        modifier = Modifier
                            .weight(weight)
                            .height(72.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = bgColor)
                    ) {
                        Text(
                            text = btn,
                            color = textColor,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

private fun evaluateSimpleExpr(expr: String): String {
    val tokens = expr.trim().split(" ")
    if (tokens.size < 3) return tokens.firstOrNull() ?: "0"
    val num1 = tokens[0].toDoubleOrNull() ?: 0.0
    val op = tokens[1]
    val num2 = tokens[2].toDoubleOrNull() ?: 0.0
    val res = when (op) {
        "+" -> num1 + num2
        "-" -> num1 - num2
        "×" -> num1 * num2
        "÷" -> if (num2 != 0.0) num1 / num2 else Double.NaN
        else -> num2
    }
    return if (res.isNaN()) "Error" else if (res % 1.0 == 0.0) res.toLong().toString() else res.toString()
}
