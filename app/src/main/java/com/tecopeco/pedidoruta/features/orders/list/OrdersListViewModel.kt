package com.tecopeco.pedidoruta.features.orders.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecopeco.pedidoruta.data.db.OrdersDao
import com.tecopeco.pedidoruta.data.db.OrderEntity
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

class OrdersListViewModel(
    dao: OrdersDao
) : ViewModel() {

    val orders: StateFlow<List<OrderEntity>> =
        dao.lastOrdersFlow()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}
