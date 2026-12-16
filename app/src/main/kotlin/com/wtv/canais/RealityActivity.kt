package com.wtv.canais

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.wtv.canais.data.DataRepository
import com.wtv.canais.model.NavTabId
import com.wtv.canais.model.RealityCamera
import com.wtv.canais.ui.NavBarController
import com.wtv.canais.ui.PlayerHelper

class RealityActivity : AppCompatActivity() {

    private lateinit var navBar: NavBarController
    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private var activeId: String? = null
    private lateinit var adapter: CameraAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_reality)

        navBar = NavBarController(this, findViewById(R.id.nav_bar_root), NavTabId.REALITY)
        navBar.bind()

        playerView = findViewById(R.id.reality_main_player)
        playerView.useController = false
        player = PlayerHelper.buildPlayer(this).also { playerView.player = it }

        val cameras = DataRepository.realityCameras
        val rv = findViewById<RecyclerView>(R.id.reality_cameras_rv)
        rv.layoutManager = LinearLayoutManager(this)
        adapter = CameraAdapter(cameras) { cam -> selectCamera(cam) }
        rv.adapter = adapter

        cameras.firstOrNull()?.let { selectCamera(it) }
    }

    private fun selectCamera(cam: RealityCamera) {
        activeId = cam.id
        adapter.setActive(cam.id)
        player?.let { PlayerHelper.playUrl(it, cam.streamUrl) }
    }

    override fun onDestroy() {
        super.onDestroy()
        navBar.release()
        player?.release()
        player = null
    }

    private class CameraAdapter(
        private val items: List<RealityCamera>,
        private val onClick: (RealityCamera) -> Unit
    ) : RecyclerView.Adapter<CameraAdapter.VH>() {
        private var activeId: String? = null

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val idx: TextView = v.findViewById(R.id.rc_index)
            val title: TextView = v.findViewById(R.id.rc_title)
        }

        fun setActive(id: String) {
            activeId = id
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_reality_camera, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val c = items[position]
            holder.idx.text = c.index.toString()
            holder.title.text = c.title
            holder.itemView.isSelected = c.id == activeId
            holder.itemView.setOnClickListener { onClick(c) }
        }

        override fun getItemCount(): Int = items.size
    }
}
